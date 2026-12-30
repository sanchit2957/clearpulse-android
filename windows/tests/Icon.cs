using System.Drawing;
using System.Drawing.Drawing2D;
using System.Drawing.Imaging;
using System.IO;
class IconMaker {
    static void Main(){
        var image=new Bitmap(256,256);using(var g=Graphics.FromImage(image)){
            g.SmoothingMode=SmoothingMode.AntiAlias;
            g.FillEllipse(new SolidBrush(Color.FromArgb(16,44,57)),1,1,254,254);
            g.DrawEllipse(new Pen(Color.FromArgb(103,228,188),14),29,29,198,198);
            g.DrawLines(new Pen(Color.White,13){StartCap=LineCap.Round,EndCap=LineCap.Round,LineJoin=LineJoin.Round},
                new Point[]{new Point(54,130),new Point(89,130),new Point(110,83),new Point(139,171),new Point(160,130),new Point(201,130)});
        }
        using(var stream=new MemoryStream())using(var w=new BinaryWriter(File.Create("pulse.ico"))){
            image.Save(stream,ImageFormat.Png);
            w.Write(new byte[]{0,0,1,0,1,0,0,0,0,0,1,0,32,0});w.Write((int)stream.Length);w.Write(22);w.Write(stream.ToArray());
        }
    }
}
