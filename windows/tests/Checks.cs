using System;
using System.Linq;
using System.IO;
using System.Threading;
using ClearPulse;
using System.Collections.Generic;
class Checks {
    static string temp;
    static string FileAt(string name,int size,int age){
        var path=Path.Combine(temp,name);Directory.CreateDirectory(Path.GetDirectoryName(path));
        File.WriteAllBytes(path,new byte[size]);File.SetLastWriteTimeUtc(path,DateTime.UtcNow.AddDays(-age));return path;
    }
    static void Check(bool value,string message){if(!value)throw new Exception(message);Console.WriteLine("PASS  "+message);}
    static void Main(){
        temp=Path.Combine(Path.GetTempPath(),"ClearPulse-test-"+Guid.NewGuid().ToString("N"));Directory.CreateDirectory(temp);
        try{
            var a=FileAt("cache/stale.tmp",103,12);
            var b=FileAt("cache/new.tmp",8,1);
            var c=FileAt("cache/changed.tmp",13,10);
            var d=FileAt("cache/keep.txt",17,90);
            var e=FileAt("private/photos.tmp",21,40);
            var rule=new Rule("Fixtures",Path.Combine(temp,"cache"),7,true,".tmp");
            var scan=Engine.Walk(new[]{rule,rule},CancellationToken.None,null);
            Check(scan.Files.Count==2&&scan.Files.Sum(i=>i.Length)==116,"Age, type, folder and duplicate-root filtering");
            File.AppendAllText(c,"changed");
            var items=scan.Files;
            var rejected=Engine.Clean(items,new List<Rule>(),CancellationToken.None,null,i=>{throw new Exception("unexpected deletion");});
            Check(rejected.Skipped==2,"Reject items outside the approved rule list");
            var r=Engine.Clean(items,new List<Rule>{rule},CancellationToken.None,null,i=>{
                if(PC.Windows)return WinDelete.Remove(i);
                File.Delete(i.Path);return !File.Exists(i.Path);
            });
            Check(r.Removed==1&&r.Skipped==1&&r.Bytes==103&&!File.Exists(a),"Delete only unchanged reviewed files, count bytes");
            Check(new[]{b,c,d,e}.All(File.Exists),"Preserve personal files, recent and changed files");
            FileAt("files/one",1048576,1);FileAt("files/two",1048576,1);
            var other=FileAt("files/three",1048576,1);
            using(var stream=File.OpenWrite(other)){stream.WriteByte(23);}
            var inventory=Engine.Walk(new[]{new Rule("Read-only",temp,0)},CancellationToken.None,null,true);
            var matches=Engine.Copies(inventory,CancellationToken.None);
            Check(matches.Count==2&&matches.All(i=>i.Path!=other),"Match duplicate contents and reject equal-sized different files");
            bool stopped=false;
            try{Engine.Walk(new[]{rule},new CancellationToken(true),null);}catch(OperationCanceledException){stopped=true;}
            Check(stopped,"Cancel an active scan");
            if(PC.Windows){
                Check(PC.Ram()!="Unavailable","Read Windows RAM");
                var bin=PC.Bin(); Console.WriteLine("Recycle Bin bytes = "+bin.Bytes); Check(bin.Bytes>=0,"Read Windows Recycle Bin");
            }
        }finally{Directory.Delete(temp,true);}
    }
}
