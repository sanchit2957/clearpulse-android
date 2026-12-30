using System;
using System.Linq;
using System.Text;
using System.IO;
using System.Collections.Generic;
using System.Runtime.InteropServices;
using System.Threading;
using Microsoft.Win32.SafeHandles;

namespace ClearPulse {
internal class Rule {
    public readonly string Root, Title, Suffix;
    public readonly int Days;
    public readonly bool Recommended;
    public Rule(string title,string path,int days,bool recommended=false,string suffix="") {
        var full=Path.GetFullPath(path); Root=full==Path.GetPathRoot(full)?full:full.TrimEnd(Path.DirectorySeparatorChar);
        Title=title;Days=days;Recommended=recommended;Suffix=suffix;
    }
    public bool Accept(FileInfo f) {
        return f.FullName.StartsWith(Root+Path.DirectorySeparatorChar,StringComparison.OrdinalIgnoreCase)
            && f.LastWriteTimeUtc < DateTime.UtcNow.AddDays(-Days)
            && f.LastWriteTimeUtc.Year>=1980
            && (Suffix=="" || f.Name.EndsWith(Suffix,StringComparison.OrdinalIgnoreCase))
            && !f.Name.Equals("desktop.ini",StringComparison.OrdinalIgnoreCase)
            && !f.Name.Equals("ClearPulse.exe",StringComparison.OrdinalIgnoreCase);
    }
}
internal class Item {
    public readonly string Path;
    public readonly long Length;
    public readonly DateTime Modified;
    public readonly Rule Rule;
    public Item(FileInfo f,Rule rule) { Path=f.FullName; Length=f.Length;Modified=f.LastWriteTimeUtc;Rule=rule; }
    public bool Current() {
        try {
            var f=new FileInfo(Path);
            return f.Exists && Engine.Real(Path) && f.Length==Length && f.LastWriteTimeUtc==Modified && Rule.Accept(f);
        } catch {return false;}
    }
}
internal class Scan {
    public readonly List<Item> Files=new List<Item>();
    public int Skipped, Checked;
    public bool Limited;
}
internal class Result {
    public long Bytes;
    public int Removed,Skipped;
}
internal static class Engine {
    public static string Local=Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData);
    public static string Roam=Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData);
    public static List<Rule> Rules() {
        var r=new List<Rule>();
        Add(r,Local,"Temp","User temporary files",7,true);
        Add(r,Environment.GetFolderPath(Environment.SpecialFolder.Windows),"Temp","Windows temporary files",14);
        Add(r,Local,"CrashDumps","Crash dumps",14,false,".dmp");
        Add(r,Local,@"Microsoft\Windows\WER\ReportArchive","Error reports",30);
        Add(r,Local,"D3DSCache","DirectX shader cache",14);
        Add(r,Local,@"NVIDIA\DXCache","Graphics shader cache",14);
        Add(r,Local,@"NVIDIA\GLCache","Graphics shader cache",14);
        Add(r,Local,@"AMD\DxCache","Graphics shader cache",14);
        foreach(var pair in new[]{new[]{"Chrome",@"Google\Chrome\User Data"},new[]{"Edge",@"Microsoft\Edge\User Data"},
          new[]{"Brave",@"BraveSoftware\Brave-Browser\User Data"},new[]{"Vivaldi",@"Vivaldi\User Data"},new[]{"Firefox",@"Mozilla\Firefox\Profiles"}}) {
            if(String.IsNullOrEmpty(Local)) continue;
            string root=Path.Combine(Local,pair[1]);
            if(!Real(root))continue;
            try {foreach(var p in Directory.GetDirectories(root)) {
                string name=Path.GetFileName(p);
                if(pair[0]=="Firefox") Add(r,p,@"cache2\entries","Firefox cache",2,true);
                else if(name=="Default"||name.StartsWith("Profile ",StringComparison.OrdinalIgnoreCase))
                    foreach(var part in new[]{@"Cache\Cache_Data","Code Cache","GPUCache"})
                        Add(r,p,part,pair[0]+" cache",2,true);
            }}catch(IOException){}catch(UnauthorizedAccessException){}
        }
        foreach(var app in new[]{"Discord","Code","Slack","Spotify","Teams"}) {
            string dir=app=="Teams"?@"Microsoft\Teams":app;
            foreach(var part in new[]{@"Cache\Cache_Data","Code Cache","GPUCache"})
                Add(r,Roam,Path.Combine(dir,part),(app=="Code"?"VS Code":app)+" cache",7,true);
        }
        return r;
    }
    static void Add(List<Rule> rules,string root,string sub,string title,int days,bool on=false,string suffix=""){
        if(!String.IsNullOrWhiteSpace(root)&&Path.IsPathRooted(root))
            rules.Add(new Rule(title,Path.Combine(root,sub),days,on,suffix));
    }
    const FileAttributes Unsafe=FileAttributes.ReparsePoint|FileAttributes.Offline|FileAttributes.System|FileAttributes.Encrypted;
    public static bool Real(string path) {
        try {
            var full=Path.GetFullPath(path);
            while(full!=null && full!=Path.GetPathRoot(full)) {
                if((File.GetAttributes(full)&(FileAttributes.ReparsePoint|FileAttributes.Offline))!=0)return false;
                full=Path.GetDirectoryName(full);
            }
            return true;
        }catch{return false;}
    }
    public static Scan Walk(IEnumerable<Rule> rules,CancellationToken ct,Action<int> progress,bool inventory=false) {
        var s=new Scan();var known=new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        foreach(var rule in rules) {
            if(!Directory.Exists(rule.Root))continue;
            if(!Real(rule.Root)){s.Skipped++;continue;}
            var stack=new Stack<string>();stack.Push(rule.Root);
            while(stack.Count>0) {
                ct.ThrowIfCancellationRequested();
                var dir=stack.Pop();
                if(!Real(dir)){s.Skipped++;continue;}
                try {
                    foreach(var path in Directory.EnumerateFileSystemEntries(dir)) {
                        ct.ThrowIfCancellationRequested();
                        if(++s.Checked%1000==0 && progress!=null)progress(s.Checked);
                        if(s.Checked>500000||s.Files.Count>=120000){s.Limited=true;return s;}
                        try {
                            var a=File.GetAttributes(path);
                            if((a&Unsafe)!=0){s.Skipped++;continue;}
                            if((a&FileAttributes.Directory)!=0){
                                string n=Path.GetFileName(path);
                                if(n.Equals("$Recycle.Bin",StringComparison.OrdinalIgnoreCase)||n.Equals("System Volume Information",StringComparison.OrdinalIgnoreCase))continue;
                                stack.Push(path);continue;
                            }
                            var f=new FileInfo(path);
                            if(inventory ? f.Length<1048576 : (a&FileAttributes.ReadOnly)!=0||!rule.Accept(f))continue;
                            if(known.Add(f.FullName))s.Files.Add(new Item(f,rule));
                        }catch(IOException){s.Skipped++;}catch(UnauthorizedAccessException){s.Skipped++;}
                    }
                }catch(IOException){s.Skipped++;}catch(UnauthorizedAccessException){s.Skipped++;}
            }
        }
        return s;
    }
    public static Result Clean(IEnumerable<Item> selection,List<Rule> allowed,CancellationToken ct,Action<int> progress,Func<Item,bool> unlink) {
        var result=new Result();int i=0;
        foreach(var item in selection) {
            if(ct.IsCancellationRequested)break;
            if(++i%100==0 && progress!=null)progress(i);
            try {
                if(allowed.Contains(item.Rule)&&item.Current()&&unlink(item)) {
                    result.Removed++;result.Bytes+=item.Length;
                } else result.Skipped++;
            }catch(IOException){result.Skipped++;}catch(UnauthorizedAccessException){result.Skipped++;}
        }
        return result;
    }
    // Comparison is read-only. Always confirm full contents before listing a pair.
    public static List<Item> Copies(Scan scan,CancellationToken ct) {
        var output=new List<Item>();
        foreach(var set in scan.Files.GroupBy(i=>i.Length).Where(g=>g.Count()>1).OrderByDescending(g=>g.Key)){
            var byDigest=new Dictionary<string,List<Item>>();
            foreach(var i in set){
                ct.ThrowIfCancellationRequested();
                if(!Real(i.Path))continue;
                try {
                    using(var stream=File.OpenRead(i.Path))
                    using(var sha=System.Security.Cryptography.SHA256.Create()) {
                        var block=new byte[131072];int n;
                        while((n=stream.Read(block,0,block.Length))>0){ct.ThrowIfCancellationRequested();sha.TransformBlock(block,0,n,block,0);}
                        sha.TransformFinalBlock(block,0,0);
                        var k=Convert.ToBase64String(sha.Hash);
                        if(!byDigest.ContainsKey(k))byDigest[k]=new List<Item>();
                        byDigest[k].Add(i);
                    }
                }catch(IOException){scan.Skipped++;}catch(UnauthorizedAccessException){scan.Skipped++;}
            }
            foreach(var group in byDigest.Values.Where(g=>g.Count>1))output.AddRange(group);
        }
        return output;
    }
}
internal static class WinDelete {
    [StructLayout(LayoutKind.Sequential)]struct Info{
        public uint Attr,CreatedLow,CreatedHigh,ReadLow,ReadHigh,WriteLow,WriteHigh,Volume,SizeHigh,SizeLow,Links,IndexHi,IndexLo;
    }
    [DllImport("kernel32.dll",CharSet=CharSet.Unicode)]static extern SafeFileHandle CreateFile(string file,uint access,uint share,IntPtr sec,uint creation,uint flags,IntPtr template);
    [DllImport("kernel32.dll")]static extern bool GetFileInformationByHandle(SafeFileHandle h,out Info i);
    [DllImport("kernel32.dll",CharSet=CharSet.Unicode)]static extern uint GetFinalPathNameByHandle(SafeFileHandle h,StringBuilder b,uint n,uint flags);
    [DllImport("kernel32.dll")]static extern bool SetFileInformationByHandle(SafeFileHandle h,int what,ref int disposition,int size);
    public static bool Remove(Item file) {
        // Exclusive delete handle. Refuse link targets, changed files and multiple hard links.
        using(var h=CreateFile(file.Path,0x10080,0,IntPtr.Zero,3,0x00200000,IntPtr.Zero)){
            Info info;
            if(h.IsInvalid||!GetFileInformationByHandle(h,out info)||info.Links!=1||
                (info.Attr & (uint)(FileAttributes.ReadOnly|FileAttributes.System|FileAttributes.Offline|FileAttributes.Directory|FileAttributes.ReparsePoint|FileAttributes.Encrypted))!=0)return false;
            if((((long)info.SizeHigh<<32)|info.SizeLow)!=file.Length||
                (((long)info.WriteHigh<<32)|info.WriteLow)!=file.Modified.ToFileTimeUtc())return false;
            var b=new StringBuilder(32768);uint length=GetFinalPathNameByHandle(h,b,32768,0);
            if(length==0||length>=32768||!String.Equals(b.ToString(),@"\\?\"+file.Path,StringComparison.OrdinalIgnoreCase))return false;
            int remove=1;
            if(!SetFileInformationByHandle(h,4,ref remove,4))return false;
        }
        return !File.Exists(file.Path);
    }
}
}
