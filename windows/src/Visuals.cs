using System;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Windows.Forms;

namespace ClearPulse {
internal static class Style {
    public static Color C(string hex){return ColorTranslator.FromHtml("#"+hex);}
    public static Color Ink=C("102C39"),Muted=C("536C78"),Mid=C("A7BCC6"),Mint=C("67E4BC"),Teal=C("00735E"),Pale=C("E1F5ED"),Bg=C("F2F6F7"),White=Color.White,Line=C("DFE9EB");
    public static Font F(float size,bool bold=false){return new Font(PC.Windows?"Segoe UI":"Open Sans",size,bold?FontStyle.Bold:FontStyle.Regular,GraphicsUnit.Pixel);}
    public static GraphicsPath Round(Rectangle r,int radius) {
        var p=new GraphicsPath();int d=radius*2;
        p.AddArc(r.Left,r.Top,d,d,180,90);p.AddArc(r.Right-d,r.Top,d,d,270,90);
        p.AddArc(r.Right-d,r.Bottom-d,d,d,0,90);p.AddArc(r.Left,r.Bottom-d,d,d,90,90);p.CloseFigure();return p;
    }
    public static void Icon(Graphics g,int id,float x,float y,Color c,float ratio=1){
        var state=g.Save();g.SmoothingMode=SmoothingMode.AntiAlias;g.TranslateTransform(x,y);g.ScaleTransform(ratio,ratio);
        using(var p=new Pen(c,1.8f){StartCap=LineCap.Round,EndCap=LineCap.Round,LineJoin=LineJoin.Round}){
            switch(id){
            case 0:for(int a=2;a<20;a+=11)for(int b=2;b<20;b+=11)g.DrawRectangle(p,a,b,7,7);break;
            case 1:g.DrawEllipse(p,2,2,14,14);g.DrawLine(p,14,14,21,21);g.DrawLine(p,6,9,12,9);g.DrawLine(p,9,6,9,12);break;
            case 2:g.DrawArc(p,2,2,19,19,5,262);g.DrawLines(p,new[]{new Point(11,2),new Point(11,12),new Point(21,12)});g.DrawArc(p,15,1,7,7,270,90);break;
            case 3:g.DrawRectangle(p,2,3,19,16);g.DrawLine(p,2,8,21,8);g.DrawLine(p,7,9,7,18);break;
            case 4:g.DrawLines(p,new[]{new Point(2,18),new Point(10,10),new Point(14,14),new Point(21,4)});g.DrawLine(p,15,4,21,4);g.DrawLine(p,21,4,21,10);break;
            case 5:g.DrawEllipse(p,2,2,18,18);g.DrawEllipse(p,8,8,6,6);g.DrawLine(p,12,12,20,20);break;
            case 6:g.DrawLine(p,2,5,21,5);g.DrawLine(p,8,2,15,2);g.DrawLines(p,new[]{new Point(5,6),new Point(6,20),new Point(17,20),new Point(18,6)});g.DrawLine(p,10,9,10,16);g.DrawLine(p,13,9,13,16);break;
            case 7:g.DrawEllipse(p,1,1,21,21);g.DrawLines(p,new[]{new Point(4,12),new Point(8,12),new Point(10,7),new Point(13,16),new Point(15,12),new Point(19,12)});break;
            case 8:g.DrawLines(p,new[]{new Point(2,7),new Point(10,7),new Point(10,3),new Point(21,12),new Point(10,20),new Point(10,16),new Point(2,16)});break;
            }
        }g.Restore(state);
    }
}
internal class Sheet:Panel {
    public Color Face=Color.White;
    public bool Hero;
    public double Used;
    public Sheet(){DoubleBuffered=true;BackColor=Color.Transparent;}
    protected override void OnPaintBackground(PaintEventArgs e){
        var g=e.Graphics;g.SmoothingMode=SmoothingMode.AntiAlias;
        g.Clear(Parent.BackColor);
        using(var path=Style.Round(new Rectangle(0,0,Width-1,Height-1),18)){
            if(Hero){
                using(var b=new LinearGradientBrush(ClientRectangle,Style.C("102E41"),Style.C("0A564D"),16f))g.FillPath(b,path);
                g.SetClip(path);
                int x=Width-148,y=Height/2;
                using(var line=new Pen(Color.FromArgb(26,Style.Mint),1))
                    for(int i=107;i<370;i+=15)g.DrawEllipse(line,x-i,y-i,i*2,i*2);
                using(var p=new Pen(Style.C("36665F"),13))g.DrawEllipse(p,x-75,y-75,150,150);
                using(var p=new Pen(Style.Mint,13){StartCap=LineCap.Round,EndCap=LineCap.Round})
                    if(Used>0)g.DrawArc(p,x-75,y-75,150,150,-90,(float)(360*Used));
                using(var f=Style.F(32,true))TextRenderer.DrawText(g,Used.ToString("0%"),f,new Rectangle(x-70,y-34,140,48),Color.White,TextFormatFlags.HorizontalCenter|TextFormatFlags.VerticalCenter);
                using(var f=Style.F(13))TextRenderer.DrawText(g,"used",f,new Rectangle(x-70,y+11,140,23),Style.Mid,TextFormatFlags.HorizontalCenter);
                g.ResetClip();
            }else{
                using(var b=new SolidBrush(Face))g.FillPath(b,path);
                using(var p=new Pen(Style.Line))g.DrawPath(p,path);
            }
        }
    }
}
internal class ActionButton:Button {
    public int Symbol=-1;
    public Color Fill,Hover;
    public bool LeftText;
    bool over;
    public ActionButton(){FlatStyle=FlatStyle.Flat;FlatAppearance.BorderSize=0;DoubleBuffered=true;Cursor=Cursors.Hand;UseVisualStyleBackColor=false;SetStyle(ControlStyles.SupportsTransparentBackColor,true);}
    protected override void OnMouseEnter(EventArgs e){base.OnMouseEnter(e);over=true;Invalidate();}
    protected override void OnMouseLeave(EventArgs e){base.OnMouseLeave(e);over=false;Invalidate();}
    protected override void OnPaint(PaintEventArgs e){
        var g=e.Graphics;g.SmoothingMode=SmoothingMode.AntiAlias;
        using(var p=Style.Round(new Rectangle(0,0,Width-1,Height-1),10))
        using(var b=new SolidBrush(Enabled?(over?Hover:Fill):Style.Line))g.FillPath(b,p);
        var ink=Enabled?ForeColor:Style.Muted;
        if(Symbol>=0)Style.Icon(g,Symbol,14,(Height-22)/2,ink);
        int l=Symbol>=0?48:8;
        TextRenderer.DrawText(g,Text,Font,new Rectangle(l,0,Width-l-6,Height),ink,(LeftText?TextFormatFlags.Left:TextFormatFlags.HorizontalCenter)|TextFormatFlags.VerticalCenter|TextFormatFlags.EndEllipsis|TextFormatFlags.NoPrefix);
        if(Focused&&ShowFocusCues)ControlPaint.DrawFocusRectangle(g,new Rectangle(4,4,Width-8,Height-8),ink,Fill);
    }
}
}
