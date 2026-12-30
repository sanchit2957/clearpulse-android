using System;
using System.Linq;
using System.IO;
using System.Collections.Generic;
using System.Runtime.InteropServices;
using Microsoft.Win32;

namespace ClearPulse {
internal static class PC {
    public static bool Windows { get { return Environment.OSVersion.Platform==PlatformID.Win32NT; } }
    public struct Trash {public long Bytes,Count;}
    [DllImport("shell32.dll",CharSet=CharSet.Unicode)]static extern int SHQueryRecycleBin(string drive,IntPtr info);
    static bool ReadBin(string drive,out Trash result){
        result=new Trash{Bytes=-1};
        var buffer=Marshal.AllocHGlobal(24);
        try{
            foreach(int size in new[]{24,20}){
                Marshal.Copy(new byte[24],0,buffer,24);
                Marshal.WriteInt32(buffer,size);
                int hr=SHQueryRecycleBin(drive,buffer);
                if(hr!=0)continue;
                long bytes=Marshal.ReadInt64(buffer,size-16),count=Marshal.ReadInt64(buffer,size-8);
                if(bytes<0||count<0||count>Int32.MaxValue)continue;
                result=new Trash{Bytes=bytes,Count=count};return true;
            }
            return false;
        }finally{Marshal.FreeHGlobal(buffer);}
    }
    [DllImport("shell32.dll",CharSet=CharSet.Unicode)]public static extern int SHEmptyRecycleBin(IntPtr owner,string drive,uint flags);
    [StructLayout(LayoutKind.Sequential)]struct Memory{public uint Length,Load;public ulong Total,Free,Page,AvailPage,Virtual,AvailVirtual,Extra;}
    [DllImport("kernel32.dll")]static extern bool GlobalMemoryStatusEx(ref Memory memory);
    public static Trash Bin(){
        if(!Windows)return new Trash{Bytes=-1};
        Trash t;
        if(ReadBin(null,out t))return t;
        try{
            var sum=new Trash();int volumes=0;
            foreach(var d in Drives()){
                if(!ReadBin(d.Name,out t))return new Trash{Bytes=-1};
                sum.Bytes+=t.Bytes;sum.Count+=t.Count;volumes++;
            }
            if(volumes>0)return sum;
        }catch(IOException){}catch(UnauthorizedAccessException){}
        return new Trash{Bytes=-1};
    }
    public static string Ram(){
        var m=new Memory{Length=(uint)Marshal.SizeOf(typeof(Memory))};
        return Windows&&GlobalMemoryStatusEx(ref m)?Size((long)(m.Total-m.Free))+" of "+Size((long)m.Total):"Unavailable";
    }
    public static string Size(long value){
        if(value<0)return "Unavailable";
        string[] units={"B","KB","MB","GB","TB","PB"};double n=value;int i=0;
        while(n>=1024&&i<units.Length-1){n/=1024;i++;}
        return n.ToString(i==0?"0":"0.#")+" "+units[i];
    }
    public static IEnumerable<DriveInfo> Drives(){
        return DriveInfo.GetDrives().Where(d=>d.IsReady && d.DriveType==DriveType.Fixed);
    }
    public static List<string[]> Apps(bool startup){
        var list=new List<string[]>();var seen=new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        if(!Windows)return list;
        foreach(var hive in new[]{RegistryHive.CurrentUser,RegistryHive.LocalMachine})
        foreach(var view in new[]{RegistryView.Registry64,RegistryView.Registry32}) {
            string scope=hive==RegistryHive.CurrentUser?"Current user":"All users";
            try {
                using(var root=RegistryKey.OpenBaseKey(hive,view))
                using(var k=root.OpenSubKey(@"SOFTWARE\Microsoft\Windows\CurrentVersion\"+(startup?"Run":"Uninstall"))){
                    if(k==null)continue;
                    if(startup){
                        foreach(string name in k.GetValueNames())if(seen.Add(scope+"|"+name))list.Add(new[]{name,scope,"Registry · Run"});
                    }else foreach(string key in k.GetSubKeyNames()){
                        try{using(var a=k.OpenSubKey(key)){
                            if(a==null||Convert.ToString(a.GetValue("SystemComponent"))=="1")continue;
                            var name=Convert.ToString(a.GetValue("DisplayName"));
                            if(String.IsNullOrWhiteSpace(name)||!seen.Add(name))continue;
                            long kb;long.TryParse(Convert.ToString(a.GetValue("EstimatedSize")),out kb);
                            string date=Convert.ToString(a.GetValue("InstallDate"));DateTime dt;
                            list.Add(new[]{name,Convert.ToString(a.GetValue("Publisher")),kb>0?Size(kb*1024):"—",
                                DateTime.TryParseExact(date,"yyyyMMdd",null,System.Globalization.DateTimeStyles.None,out dt)?dt.ToString("dd MMM yyyy"):"—",kb.ToString()});
                        }}catch(UnauthorizedAccessException){}catch(IOException){}
                    }
                }
            }catch(UnauthorizedAccessException){}catch(IOException){}catch(System.Security.SecurityException){}
        }
        if(startup)foreach(var location in new[]{Environment.SpecialFolder.Startup,Environment.SpecialFolder.CommonStartup}){
            try {string folder=Environment.GetFolderPath(location);if(Directory.Exists(folder))
                foreach(var file in Directory.GetFiles(folder))if(!file.EndsWith("desktop.ini",StringComparison.OrdinalIgnoreCase))
                    list.Add(new[]{Path.GetFileNameWithoutExtension(file),location==Environment.SpecialFolder.Startup?"Current user":"All users","Startup folder"});}
            catch(IOException){}catch(UnauthorizedAccessException){}
        }
        return startup?list.OrderBy(a=>a[0]).ToList():list.OrderByDescending(a=>long.Parse(a[4])).ToList();
    }
}
}
