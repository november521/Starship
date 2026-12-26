import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import javax.imageio.ImageIO;

/** Deterministic, original artwork for the shipboard console. Run from the project root, using a JDK only. */
final class BridgeArt {
    static final Path ART=Path.of("src/main/resources/assets/starship");
    static final BufferedImage sheet=new BufferedImage(2048,2048,BufferedImage.TYPE_INT_ARGB);
    static Graphics2D g=sheet.createGraphics();
    static final Color ICE=new Color(0xacffff), WHITE=Color.WHITE;
    static Color c(int hex) { return new Color(hex,true); }
    static void quality(Graphics2D gr) {
        gr.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        gr.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        gr.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL,RenderingHints.VALUE_STROKE_PURE);
    }
    static void fill(Shape shape, Paint paint) {g.setPaint(paint);g.fill(shape);}
    static void line(Shape shape, float w, Paint paint) {
        g.setStroke(new BasicStroke(w,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));g.setPaint(paint);g.draw(shape);
    }
    static void stroke(float w,Paint paint,double...p){line(path(p),w,paint);}
    static Path2D path(double... p) {
        var s=new Path2D.Double();s.moveTo(p[0],p[1]);
        for(int i=2;i<p.length;i+=2)s.lineTo(p[i],p[i+1]); return s;
    }
    static Shape oval(double x,double y,double rx,double ry) {return new Ellipse2D.Double(x-rx,y-ry,rx*2,ry*2);}
    static Shape disc(double x,double y,double r){return oval(x,y,r,r);}
    static Shape round(double x,double y,double w,double h,double r) {
        return new RoundRectangle2D.Double(x,y,w,h,r*2,r*2);
    }
    static Shape arc(double x,double y,double r,double a,double sweep) {
        return new Arc2D.Double(x-r,y-r,r*2,r*2,a,sweep,Arc2D.OPEN);
    }
    static LinearGradientPaint grad(float x,float y,float xx,float yy,int...color) {
        float[] stops=new float[color.length];Color[] colors=new Color[color.length];
        for(int i=0;i<color.length;i++){stops[i]=i/(float)(color.length-1);colors[i]=c(color[i]);}
        return new LinearGradientPaint(x,y,xx,yy,stops,colors);
    }
    static RadialGradientPaint radial(float x,float y,float radius,int...color) {
        float[] stops=new float[color.length];Color[] colors=new Color[color.length];
        for(int i=0;i<color.length;i++){stops[i]=i/(float)(color.length-1);colors[i]=c(color[i]);}
        return new RadialGradientPaint(x,y,radius,stops,colors);
    }

    // A pair of swept, open sails, derived from the silhouette of Gungnir's bow.
    static void insignia() {
        g.translate(448,0);
        fill(path(7,87,54,10,71,40,55,31,33,72),grad(54,10,22,88,0xffffffff,0xff99faff));
        fill(path(56,45,64,61,40,91),grad(56,44,41,91,0xffabfffa,0xff25cbea));
        fill(path(60,36,77,46,106,97,78,82),grad(65,32,98,96,0xffe6feff,0xff46d8fd));
        // Light column projected between the flight deck pedestal and the ship.
        for(int y=0;y<374;y++) {
            double h=y/374.;
            double ray=94*h*h*(1.-.27*Math.cos(h*Math.PI));
            for(int x=0;x<112;x++) {
                double v=(x-56)/56.;
                double u=v*(1.+.65*h);
                double t=Math.max(0,1-u*u);
                double flare=.9+.11*Math.cos(32*u)+.075*Math.cos(66*u);
                if(t>0)fill(new Rectangle(x,128+y,1,1),c(((int)(ray*t*t*flare)<<24)|0x55eaff));
            }
        }
        g.translate(-448,0);
    }

    static void surfaces() {
        g.translate(560,0);
        // A nine-slice lens. The centre is coloured by the live scene behind the window.
        fill(round(2,3,220,220,42),c(0x35082038));
        fill(round(3,2,218,218,41),grad(0,2,0,220,0xdf107db0,0xd5064e88,0xcf043769,0xcf063763,0xd7032a53));
        line(round(3,2,218,218,41),3,grad(0,2,0,221,0xffa7f9ff,0xf054d8fb,0xb638b6ef,0xcb5acdfa));
        line(round(7,6,210,210,37),1.7f,grad(0,8,0,216,0xb1a9f4ff,0x384ed8ff,0x406ad6ff));
        line(round(11,10,202,202,33),6,grad(0,10,0,220,0x238cdcff,0x002ea6ee,0x172bb2dd));
        g.translate(-560,0);
        // Tintable white rounded field, capsule, and soft light.
        fill(round(786,2,108,108,26),WHITE);
        fill(disc(955,56,54),WHITE);
        fill(round(786,115,108,108,54),WHITE);
        fill(disc(953,169,53),radial(953,169,53,0xffffffff,0xfaffffff,0xccffffff,0x00ffffff));
        // Pre-tinted soft quads. Keep alpha continuous down to zero in the vanilla position_tex pass.
        int[] glow = {0x731d9aff,0xb334dfff,0x4928dfff,0x93ffb042,0x84ff7467,0xba04d6ff};
        for(int i=0;i<glow.length;i++) {
            int x=832+128*(i%2), y=576+128*(i/2), rgb=glow[i]&0xffffff, alpha=glow[i]>>>24;
            fill(disc(x,y,63),radial(x,y,63,glow[i],rgb|(int)(alpha*.74)<<24,
                    rgb|(int)(alpha*.34)<<24,rgb|(int)(alpha*.066)<<24,rgb));
        }
        fill(round(1011,1009,12,14,0),WHITE);
        // Atmospheric line. It is drawn only beneath the edge of the glass.
        g.translate(0,448);
        Shape old=g.getClip();
        g.clip(new Rectangle(0,0,448,64));
        g.translate(224,32);g.scale(7,.95);
        fill(disc(0,0,31),radial(0,0,31,0xcf91f5ff,0x7d6aeaff,0x2a3cdeff,0x0831d9ff,0x0031d9ff));
        g.scale(1./7,1/.95);g.translate(-224,-32);
        g.setClip(old);g.translate(0,-448);
    }
    static void compass() {
        g.translate(224,224);
        fill(disc(0,0,222),radial(0,0,222,0x5450dbff,0x361ca3ee,0x1833bcff,0x00baffff));
        fill(disc(0,0,167),radial(-21,-41,223,0x3017a2ff,0x5c0a74d3,0x8d0260b8,0x9e004488));
        fill(disc(0,0,168),radial(0,0,168,0x0056e7ff,0x000b8acb,0x081aa7ef,0x3041c0ff,0x7f2dcbff));
        Shape old=g.getClip();g.clip(disc(0,0,166));
        // Curved longitude and latitude bands, with a true cardinal ring outside.
        for(int i=1;i<5;i++) {
            double u=i*Math.PI/10;
            line(oval(0,0,165*Math.sin(u),165),1.4f,c(0x4469dbff));
            double x=165*Math.cos(u), y=165*Math.sin(u), b=27*Math.cos(u);
            for(int d : new int[]{-1,1})line(new QuadCurve2D.Double(-x,y*d,0,y*d+b,x,y*d),1.55f,c(0x4b66e4ff));
        }
        for(int i=0;i<8;i++) {
            stroke(1.3f,c(i%2==0?0x6da0fcff:0x3274d8ff),0,-167,0,-23);
            g.rotate(Math.PI/4);
        }
        g.setClip(old);
        for(int r:new int[]{64,113,165,175,197}) line(disc(0,0,r),r==165?2.4f:1.5f,c(r==165?0xa48aeaff:0x777cdcff));
        for(int i=0;i<120;i++) {
            int n=i%10==0?13:i%5==0?9:4;
            stroke(i%10==0?3:1.7f,c(i%10==0?0xfad7fbff:0xb768cdf5),0,-191,0,-191+n);
            g.rotate(Math.PI/60);
        }
        for(int i=0;i<4;i++){
            line(arc(0,0,200,11+i*90,68),4,c(0x7c9eeaff));
            line(arc(0,0,113,8+i*90,24),3,c(0x9774e1ff));
            line(arc(0,0,65,19+i*90,17),3,c(0x6093deff));
        }
        for(int i=0;i<4;i++) {
            fill(path(-5,-194,0,-179,5,-194),i==0?c(0xffffbb4b):c(0xffc2f4ff));
            g.rotate(Math.PI/2);
        }
        line(disc(0,0,37),1.2f,c(0x7aabfaff));
        fill(disc(0,0,36),c(0x523471a0));
        g.translate(-224,-224);
        // Elliptical projection pad.
        g.translate(688,384);
        fill(disc(0,0,126),radial(0,0,126,0xb62ec5ff,0x8e20b4ff,0x4f1398ee,0x0030caff));
        for(int i=0;i<4;i++){
            line(arc(0,0,116,8+i*90,74),2,c(0x8f82e7ff));
            line(arc(0,0,90,14+i*90,56),5,c(0xd379ecff));
            line(arc(0,0,66,25+i*90,40),2,c(0x8074d2ff));
        }
        line(disc(0,0,82),2,c(0xae85eeff));
        for(int i=0;i<72;i++) {
            stroke(1.5f,c(0xa896f5ff),0,-109,0,i%3==0?-101:-105);
            g.rotate(Math.PI/36);
        }
        g.translate(-688,-384);
    }

    static void export(String name, int x, int y, int w, int h) throws IOException {
        var result=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);
        var out=result.createGraphics();quality(out);
        out.drawImage(sheet,0,0,w,h,x*2,y*2,(x+w)*2,(y+h)*2,null);
        out.dispose();
        Path path=Path.of(name);
        Files.createDirectories(path.getParent());
        ImageIO.write(result,"png",path.toFile());
    }

    public static void main(String... args) throws Exception {
        quality(g);g.scale(2,2);
        insignia();surfaces();compass();
        g.drawImage(ModelProjection.bake(ART.resolve("models"),true),0,512,384,384,null);
        g.drawImage(ModelProjection.bake(ART.resolve("models"),false),384,512,384,384,null);
        Symbols.draw();
        export(ART.resolve("textures/gui/console.png").toString(),0,0,1024,1024);
        g.dispose();
    }
}
