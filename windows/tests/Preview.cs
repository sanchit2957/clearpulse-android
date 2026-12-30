using System;
using System.Windows.Forms;
using System.Drawing;
using System.Threading.Tasks;
using ClearPulse;
class Preview {
 [STAThread]static void Main(){
    Application.EnableVisualStyles();Application.SetCompatibleTextRenderingDefault(false);
    var f=new MainWindow();
    f.Shown+=async delegate {
       try{
        foreach(int id in new[]{0,1,2,3,4,5}){
          if(id!=0)f.Go(id);await Task.Delay(500);
          using(var image=new Bitmap(f.Width,f.Height)){
           using(var g=Graphics.FromImage(image))g.CopyFromScreen(f.Left,f.Top,0,0,image.Size);
           image.Save("../screen"+id+".png");
          }
          Console.WriteLine("Screen "+id+" loaded");
        }
       }finally{f.Close();}
    };
    Application.Run(f);
 }
}
namespace ClearPulse {
internal class DriveInfo{
    public DriveInfo(string drive){}
    public string Name=@"C:\";
    public long AvailableFreeSpace=186530000000L,TotalSize=512000000000L;
    public bool IsReady=true;
    public System.IO.DriveType DriveType=System.IO.DriveType.Fixed;
    public static DriveInfo[] GetDrives(){return new[]{new DriveInfo("/")};}
}
}
