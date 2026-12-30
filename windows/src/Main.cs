using System;
using System.IO;
using System.Diagnostics;
using System.Drawing;
using System.Linq;
using System.Collections.Generic;
using System.Threading;
using System.Threading.Tasks;
using System.Windows.Forms;
using System.Reflection;
using static ClearPulse.Style;
[assembly:AssemblyTitle("ClearPulse for Windows")]
[assembly:AssemblyProduct("ClearPulse")]
[assembly:AssemblyVersion("1.0.0.0")]

namespace ClearPulse {
internal partial class MainWindow:Form {
    internal Panel body,side;
    public int W {get{return body.Width-64;}}
    int page=0;
    int h {get{return body.Height;}}
    string last="No cleanup this session",detail="Results appear after your first cleanup.";
    List<Rule> rules;
    Scan scan;
    CancellationTokenSource running;
    Label status;
    string[] names={"Overview","Smart clean","File explorer","Installed apps","Startup apps","Windows tools"};
    DriveInfo drive;
    static string root=Environment.GetFolderPath(Environment.SpecialFolder.Windows);
    internal MainWindow(){
        Text="ClearPulse   /   Windows";Font=F(14);AutoScaleMode=AutoScaleMode.None;
        StartPosition=FormStartPosition.CenterScreen; BackColor=Bg;
        MinimumSize=new Size(1010,700); ClientSize=new Size(1110,736);
        if(PC.Windows)Icon=System.Drawing.Icon.ExtractAssociatedIcon(Application.ExecutablePath);
        side=new Panel{BackColor=Ink,Dock=DockStyle.Left,Width=218};
        body=new Panel{Dock=DockStyle.Fill,BackColor=Bg};Controls.Add(body);Controls.Add(side);
        drive=new DriveInfo(PC.Windows?Path.GetPathRoot(root):"/");
        Shown+=(s,e)=>Go(0);
        var debounce=new System.Windows.Forms.Timer{Interval=150};
        debounce.Tick+=(s,e)=>{debounce.Stop();if(Visible&&running==null&&(page==0||page==5))Go(page);};
        Resize+=(s,e)=>{debounce.Stop();if(WindowState!=FormWindowState.Minimized)debounce.Start();};
        FormClosing+=(s,e)=>{if(running!=null){running.Cancel();e.Cancel=true;}};
    }
    internal static void Clear(Control parent){while(parent.Controls.Count>0)parent.Controls[0].Dispose();}
    internal static Label L(Control p,string value,int x,int y,int w,int ht,float sz,Color c,bool bold=false){
        var t=new Label{Bounds=new Rectangle(x,y,w,ht),AutoSize=false,AutoEllipsis=true,BackColor=Color.Transparent,
            ForeColor=c,Font=F(sz,bold),Text=value,UseMnemonic=false,TextAlign=ContentAlignment.MiddleLeft};
        p.Controls.Add(t);return t;
    }
    internal static ActionButton B(Control p,string text,int x,int y,int w,Action act,bool strong=false,int height=42){
        var b=new ActionButton{Text=text,Font=F(14,true),Bounds=new Rectangle(x,y,w,height),BackColor=Color.Transparent,ForeColor=strong?White:Teal,
            Fill=strong?Teal:Pale,Hover=strong?C("005749"):C("CDEDE1")};
        b.Click+=(s,e)=>act();p.Controls.Add(b);return b;
    }
    Sheet Card(int x,int y,int width,int height){
        var card=new Sheet{Bounds=new Rectangle(32+x,y,width,height)};body.Controls.Add(card);return card;
    }
    void Heading(string title,string subtitle){
        L(body,title,32,23,W-140,42,29,Ink,true);
        L(body,subtitle,33,67,W,26,14,Muted);
    }
    void Navigation(){
        Clear(side);
        var logo=new PictureBox{Bounds=new Rectangle(23,35,38,38)};
        logo.Paint+=(s,e)=>Style.Icon(e.Graphics,7,0,0,Mint,1.54f);side.Controls.Add(logo);
        L(side,"ClearPulse",68,33,150,38,23,White,true);
        L(side,"WORKSPACE",27,111,173,23,11,Mid,true);
        for(int i=0;i<names.Length;i++){
            int id=i;var b=B(side,names[i],13,146+i*53,192,()=>{if(running==null)Go(id);},false,46);
            b.Symbol=id;b.LeftText=true;b.Fill=i==page?C("214B50"):Ink;b.Hover=C("20484E");b.ForeColor=i==page?Mint:C("D3E2E7");
            b.Font=F(15,i==page);
        }
        L(side,"Offline  /  Windows",27,side.Height-87,171,25,14,Mint,true).Anchor=AnchorStyles.Bottom|AnchorStyles.Left;
        L(side,"Version 1.0.0",27,side.Height-58,164,22,13,Mid).Anchor=AnchorStyles.Bottom|AnchorStyles.Left;
    }
    internal void Go(int id){
        if(running!=null)return;
        page=id;SuspendLayout();body.SuspendLayout();side.SuspendLayout();
        Clear(body);Navigation();
        try {
            switch(id){case 0:Home();break;case 1:if(scan==null)ScanNow();else Review();break;case 2:Explorer();break;
                case 3:case 4:Apps(id==4);break;case 5:Tools();break;}
        }catch(Exception e){Clear(body);Heading("This view is unavailable",e.Message);B(body,"Try again",32,112,130,()=>Go(page));}
        side.ResumeLayout();body.ResumeLayout();ResumeLayout();
    }
    void Home(){
        Heading("Overview","Review disk space and choose what to clean.");
        B(body,"Refresh",body.Width-139,30,107,()=>Go(0),false,36);
        long free=drive.AvailableFreeSpace,total=drive.TotalSize;
        var hero=Card(0,110,W,222);hero.Hero=true;hero.Used=total>0?1-free/(double)total:0;
        L(hero,"LOCAL DISK   /   "+drive.Name,28,21,W-310,24,12,Mint,true);
        L(hero,PC.Size(free)+" free",26,48,W-300,57,40,White,true);
        L(hero,PC.Size(total-free)+" used of "+PC.Size(total),30,104,W-310,27,15,C("C0DBE0"));
        var start=B(hero,"Scan for junk",29,151,166,()=>{scan=null;Go(1);},true,44);
        start.Fill=Mint;start.Hover=C("88F1CD");start.ForeColor=Ink;
        int half=(W-16)/2;
        var bin=Card(0,348,half,132);var t=PC.Bin();
        L(bin,"Recycle Bin",20,12,half-38,27,15,Muted,true);
        L(bin,PC.Size(t.Bytes),19,39,half-36,37,25,Ink,true);
        B(bin,"Review",18,83,100,()=>Open("shell:RecycleBinFolder"),false,34);
        B(bin,"Empty bin",127,83,115,EmptyBin,false,34);
        var ram=Card(half+16,348,W-half-16,132);
        L(ram,"Memory in use",20,12,half-38,27,15,Muted,true);
        L(ram,PC.Ram(),19,39,half-36,37,23,Ink,true);
        B(ram,"Task Manager",18,83,138,()=>Open("Taskmgr.exe"),false,34);
        var summary=Card(0,496,W,125);
        L(summary,"LAST CLEANUP",21,10,W-42,23,11,Teal,true);
        L(summary,last,20,35,W-40,35,21,Ink,true);
        L(summary,detail,21,70,W-44,45,14,Muted);
        if(h>667)L(body,"Personal folders are excluded from Smart clean. You choose what gets deleted.",34,637,W,28,13,Muted);
    }
    void EmptyBin(){
        if(!PC.Windows)return;
        if(MessageBox.Show(this,"Permanently empty your Windows Recycle Bin on all drives? You cannot restore these files from the bin afterward.",
                "Empty Recycle Bin",MessageBoxButtons.YesNo,MessageBoxIcon.Warning,MessageBoxDefaultButton.Button2)!=DialogResult.Yes)return;
        var result=PC.SHEmptyRecycleBin(Handle,null,0);
        if(result!=0)MessageBox.Show(this,"The bin was already empty, the action was cancelled, or Windows could not complete it.");
        Go(0);
    }
    void Open(string dest){
        try{
            if(!PC.Windows)return;
            if(dest.EndsWith(".exe"))dest=Path.Combine(Environment.SystemDirectory,dest);
            if(dest=="shell:RecycleBinFolder")Process.Start(new ProcessStartInfo(Path.Combine(root,"explorer.exe"),dest){UseShellExecute=false});
            else Process.Start(new ProcessStartInfo(dest){UseShellExecute=true});
        }catch(Exception e){MessageBox.Show(this,e.Message,"Windows could not open this tool");}
    }
    void Tools(){
        Heading("Windows tools","Open Windows controls for system maintenance and gaming.");
        string[][] links={
            new[]{"Storage Sense","Manage automatic cleanup","ms-settings:storagepolicies"},
            new[]{"Disk Cleanup","Review system files and updates","cleanmgr.exe"},
            new[]{"Optimize Drives","Check disk optimization status","dfrgui.exe"},
            new[]{"Windows Update","Review pending updates","ms-settings:windowsupdate"},
            new[]{"Game Mode","Review gaming preferences","ms-settings:gaming-gamemode"},
            new[]{"Power settings","Check power and sleep settings","ms-settings:powersleep"},
            new[]{"Task Manager","Check CPU and memory use","Taskmgr.exe"},
            new[]{"Storage settings","Review Windows storage categories","ms-settings:storagesense"}};
        int width=(W-16)/2;
        for(int i=0;i<links.Length;i++){
            var entry=links[i];var c=Card(i%2*(width+16),112+(i/2)*126,width,112);
            L(c,entry[0],17,17,width-32,25,17,Ink,true);
            L(c,entry[1],17,45,width-32,23,13,Muted);
            B(c,"Open",15,72,87,()=>Open(entry[2]),false,30);
        }
    }
    void Apps(bool startup){
        Heading(startup?"Startup apps":"Installed apps",startup?"Registry and Startup folder entries. Check enabled status in Windows Settings.":"Desktop programs by reported size. Install date can reflect an update.");
        var values=PC.Apps(startup);
        var filter=new TextBox{Bounds=new Rectangle(32,117,235,32),Font=F(16)};
        body.Controls.Add(filter);
        B(body,startup?"Manage startup":"Manage installed apps",body.Width-244,109,212,()=>Open(startup?"ms-settings:startupapps":"ms-settings:appsfeatures"),true).Anchor=AnchorStyles.Top|AnchorStyles.Right;
        var view=Table(169,h-224,startup?new[]{"Name","Scope","Source"}:new[]{"Name","Publisher","Est. size","Install date"},
            startup?new[]{W-354,134,183}:new[]{W-434,170,98,130});
        var count=L(body,"",32,h-48,W,32,13,Muted);count.Anchor=AnchorStyles.Bottom|AnchorStyles.Left;
        Action show=()=>{
            view.BeginUpdate();view.Items.Clear();
            foreach(var v in values.Where(row=>row[0].IndexOf(filter.Text,StringComparison.CurrentCultureIgnoreCase)>=0))
                view.Items.Add(new ListViewItem(v.Take(view.Columns.Count).ToArray()));
            view.EndUpdate();count.Text=view.Items.Count+" entries listed";
        };filter.TextChanged+=(s,e)=>show();show();
    }
    ListView Table(int y,int height,string[] columns,int[] widths){
        var v=new ListView{Bounds=new Rectangle(32,y,W,height),View=View.Details,Font=F(14),FullRowSelect=true,MultiSelect=false,
            BorderStyle=BorderStyle.FixedSingle,ForeColor=Ink,BackColor=White,HideSelection=false,ShowItemToolTips=true,
            Anchor=AnchorStyles.Top|AnchorStyles.Left|AnchorStyles.Right|AnchorStyles.Bottom};
        for(int i=0;i<columns.Length;i++)v.Columns.Add(columns[i],widths[i]);body.Controls.Add(v);return v;
    }
    async void Work<T>(string heading,Func<CancellationToken,Action<int>,T> job,Action<T> finish,bool deleting=false){
        running=new CancellationTokenSource();var token=running.Token;
        Clear(body);side.Enabled=false;
        Heading(heading,deleting?"Deleting confirmed files. Stopping leaves completed deletions in place.":"You can cancel this scan at any time.");
        var progress=new ProgressBar{Bounds=new Rectangle(32,158,W,9),Style=ProgressBarStyle.Marquee};body.Controls.Add(progress);
        status=L(body,"Starting…",32,110,W,30,16,Ink,true);
        B(body,"Stop",32,195,112,()=>{if(running!=null)running.Cancel();});
        var report=new Progress<int>(n=>{if(!status.IsDisposed)status.Text=String.Format("{0:N0} entries checked",n);});
        try{
            var output=await Task.Run(()=>job(token,((IProgress<int>)report).Report));
            running.Dispose();running=null;side.Enabled=true;
            if(token.IsCancellationRequested&&!deleting){Go(0);return;}
            Clear(body);finish(output);
        }catch(OperationCanceledException){Reset();}
        catch(Exception ex){Reset();MessageBox.Show(this,ex.Message,"Operation interrupted");}
    }
    void Reset(){if(running!=null)running.Dispose();running=null;side.Enabled=true;Go(0);}
    void ScanNow(){
        Work("Scanning for junk",(ct,update)=>{rules=Engine.Rules();return Engine.Walk(rules,ct,update);},s=>{scan=s;Review();});
    }
    void Review(){
        Heading("Smart clean","Close browsers and apps first. Double-click any category to inspect the file paths.");
        var groups=scan.Files.GroupBy(f=>f.Rule.Title).OrderByDescending(g=>g.Sum(f=>f.Length)).ToList();
        var v=Table(170,h-270,new[]{"Category","Age","Files","Size"},new[]{W-354,100,85,130});v.CheckBoxes=true;
        var selected=L(body,"",33,105,W-165,48,20,Teal,true);
        B(body,"Rescan",body.Width-162,109,130,()=>{scan=null;Go(1);}).Anchor=AnchorStyles.Top|AnchorStyles.Right;
        foreach(var group in groups){
            var rule=group.First().Rule;
            var row=new ListViewItem(new[]{group.Key,rule.Days+"+ days",group.Count().ToString("N0"),PC.Size(group.Sum(f=>f.Length))});
            row.Tag=group.ToList();row.Checked=rule.Recommended;v.Items.Add(row);
        }
        Func<List<Item>> chosen=()=>v.CheckedItems.Cast<ListViewItem>().SelectMany(a=>(List<Item>)a.Tag).ToList();
        var clean=B(body,"Clean selected",body.Width-212,h-74,180,()=>Confirm(chosen()),true,46);
        clean.Anchor=AnchorStyles.Bottom|AnchorStyles.Right;
        Action refresh=()=>{var items=chosen();clean.Enabled=items.Count>0;selected.Text=groups.Count==0?"No eligible files found":PC.Size(items.Sum(i=>i.Length))+" selected   /   "+items.Count.ToString("N0")+" files";};
        v.ItemChecked+=(s,e)=>refresh();refresh();
        v.DoubleClick+=(s,e)=>{if(v.SelectedItems.Count>0)ShowPaths((List<Item>)v.SelectedItems[0].Tag);};
        v.KeyDown+=(s,e)=>{if(e.KeyCode==Keys.Enter&&v.SelectedItems.Count>0)ShowPaths((List<Item>)v.SelectedItems[0].Tag);};
        var text=L(body,(scan.Limited?"Partial scan  ·  ":"")+scan.Checked.ToString("N0")+" entries checked  ·  "+scan.Skipped.ToString("N0")+" skipped",32,h-77,W-197,46,13,Muted);
        text.Anchor=AnchorStyles.Bottom|AnchorStyles.Left|AnchorStyles.Right;
    }
    void ShowPaths(List<Item> items){
        using(var dialog=new Form{Text="Files in "+items[0].Rule.Title,StartPosition=FormStartPosition.CenterParent,Size=new Size(850,470)}){
            var list=new ListBox{Dock=DockStyle.Fill,HorizontalScrollbar=true,Font=F(14)};
            list.Items.AddRange(items.Select(i=>PC.Size(i.Length)+"     "+i.Path).ToArray());
            dialog.Controls.Add(list);dialog.ShowDialog(this);
        }
    }
    void Confirm(List<Item> chosen){
        if(chosen.Count==0)return;
        if(MessageBox.Show(this,"Permanently delete "+chosen.Count.ToString("N0")+" files ("+PC.Size(chosen.Sum(i=>i.Length))+") from the checked categories?\n\nThese files bypass the Recycle Bin. Old temporary files may include recovery data. Shader caches rebuild during gameplay.",
            "Confirm permanent cleanup",MessageBoxButtons.YesNo,MessageBoxIcon.Warning,MessageBoxDefaultButton.Button2)!=DialogResult.Yes)return;
        var before=drive.AvailableFreeSpace;
        Work("Cleaning selected files",(ct,update)=>Engine.Clean(chosen,rules,ct,update,WinDelete.Remove),r=>{
            long delta=drive.AvailableFreeSpace-before;
            last=PC.Size(r.Bytes)+" removed across "+r.Removed.ToString("N0")+" files";
            detail=DateTime.Now.ToString("g")+"   /   "+r.Skipped+" skipped, "+(chosen.Count-r.Skipped-r.Removed)+" unprocessed.   "+drive.Name+" free space change "+(delta>=0?"+":"-")+PC.Size(Math.Abs(delta));
            scan=null;Go(0);
        },true);
    }
    void Explorer(){
        Heading("File explorer","Find large files or matching copies in a folder. Results open in File Explorer for manual review.");
        var path=new TextBox{Text=Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.UserProfile),"Downloads"),Font=F(15),Bounds=new Rectangle(32,115,W-150,31)};
        body.Controls.Add(path);path.Anchor=AnchorStyles.Left|AnchorStyles.Right|AnchorStyles.Top;
        B(body,"Browse",body.Width-161,108,129,()=>{using(var dlg=new FolderBrowserDialog{ShowNewFolderButton=false})if(dlg.ShowDialog(this)==DialogResult.OK)path.Text=dlg.SelectedPath;}).Anchor=AnchorStyles.Right|AnchorStyles.Top;
        B(body,"Largest files",32,166,160,()=>FindFiles(path.Text,false),true);
        B(body,"Find duplicates",204,166,174,()=>FindFiles(path.Text,true));
        L(body,"Checks local files of 1 MB or more. Shows up to 500 large files or 5,000 matching files.",32,229,W,56,14,Muted);
        int n=0;foreach(var d in PC.Drives().Take(4)) {
            var c=Card(0,291+84*n++,W,74);
            L(c,d.Name+"    "+PC.Size(d.AvailableFreeSpace)+" free of "+PC.Size(d.TotalSize),19,14,W-193,45,16,Ink,true);
            B(c,"Use drive",W-137,17,117,()=>path.Text=d.Name);
        }
    }
    void FindFiles(string folder,bool duplicates){
        if(!Directory.Exists(folder)||!Path.IsPathRooted(folder)||folder.StartsWith(@"\\")||!Engine.Real(folder)){MessageBox.Show(this,"Choose a local folder without links.");return;}
        Scan result=null;
        Work(duplicates?"Checking matching files":"Finding large files",(ct,update)=>{
            result=Engine.Walk(new[]{new Rule("Read only",folder,0)},ct,update,true);
            return duplicates?Engine.Copies(result,ct):result.Files.OrderByDescending(i=>i.Length).Take(500).ToList();
        },items=>{
            Heading(duplicates?"Matching files":"Largest files",Math.Min(5000,items.Count)+" displayed  /  "+result.Checked.ToString("N0")+" checked  /  "+result.Skipped+" skipped"+(result.Limited?"  /  partial scan":""));
            B(body,"New search",32,105,131,()=>Go(2));
            L(body,"Double-click a result to reveal it in File Explorer.",181,108,W-164,34,14,Muted);
            var v=Table(169,h-201,new[]{"File","Size","Location"},new[]{234,106,W-370});
            v.BeginUpdate();foreach(var file in items.Take(5000)){
                var row=new ListViewItem(new[]{Path.GetFileName(file.Path),PC.Size(file.Length),Path.GetDirectoryName(file.Path)}){Tag=file.Path,ToolTipText=file.Path};v.Items.Add(row);
            }v.EndUpdate();
            v.DoubleClick+=(s,e)=>{if(v.SelectedItems.Count==0||!PC.Windows)return;
                var p=(string)v.SelectedItems[0].Tag;if(File.Exists(p))Process.Start(new ProcessStartInfo(Path.Combine(root,"explorer.exe"),"/select,\""+p+"\""){UseShellExecute=false});};
        });
    }
}
internal static class Program {
    [STAThread]static void Main(){
        Application.EnableVisualStyles();Application.SetCompatibleTextRenderingDefault(false);
        Application.Run(new MainWindow());
    }
}
}
