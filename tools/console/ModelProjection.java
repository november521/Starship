import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.GZIPInputStream;

/**
 * Bake the actual meshes into small fixed-view, depth-tested holograms.
 * The app never loads another mesh or renders a second world to display the console.
 */
final class ModelProjection {
    private static final int N = 768;
    private static final double YAW = Math.toRadians(46), PITCH = Math.toRadians(33);
    private static final double C = Math.cos(YAW), S = Math.sin(YAW);
    private static final double T = Math.cos(PITCH), U = Math.sin(PITCH);
    private final double[] depth = new double[N*N];
    private final double[] light = new double[N*N];
    private final int[] normal = new int[N*N];
    private final double scale;

    private ModelProjection(double length) {
        Arrays.fill(depth, -1e6);
        scale = N * 1.075 / length;
    }

    private record Vertex(double x, double y, double z) {}

    private Vertex project(double x, double y, double z) {
        double right = -x*C + z*S;
        double forward = x*S + z*C;
        return new Vertex(N*.5 + right*scale, N*.5 - (forward*U + y*T)*scale,
                (-forward*T + y*U)*scale);
    }

    private void triangle(Vertex a, Vertex b, Vertex c, double value, boolean lit) {
        double x1=b.x-a.x, x2=c.x-a.x, y1=b.y-a.y, y2=c.y-a.y, z1=b.z-a.z, z2=c.z-a.z;
        double determinant=x1*y2-y1*x2;
        if (Math.abs(determinant)<.001) return;
        int x0=Math.max(0,(int)Math.floor(Math.min(a.x,Math.min(b.x,c.x))));
        int y0=Math.max(0,(int)Math.floor(Math.min(a.y,Math.min(b.y,c.y))));
        int xmax=Math.min(N-1,(int)Math.ceil(Math.max(a.x,Math.max(b.x,c.x))));
        int ymax=Math.min(N-1,(int)Math.ceil(Math.max(a.y,Math.max(b.y,c.y))));
        double nx=(y1*z2-z1*y2)/determinant, ny=(z1*x2-x1*z2)/determinant;
        double nz=1/Math.sqrt(nx*nx+ny*ny+1);
        nx*=nz; ny*=nz;
        int direction=(((int)Math.round(nx*7)+8)<<8)+(((int)Math.round(ny*7)+8)<<4)+(int)Math.round(nz*7);
        double shade=lit?1.05:.045 + .45*Math.max(0,-.38*nx-.78*ny+.47*nz)+.15*value+.09*(1-nz);
        for (int y=y0;y<=ymax;y++) for (int x=x0;x<=xmax;x++) {
            double dx=x+.5-a.x, dy=y+.5-a.y;
            double w1=(dx*y2-dy*x2)/determinant,w2=(dy*x1-dx*y1)/determinant;
            if(w1<0 || w2<0 || w1+w2>1) continue;
            double z=a.z+w1*z1+w2*z2;
            int at=x+y*N;
            if(z>=depth[at]) {
                depth[at]=z;
                light[at]=shade;
                normal[at]=direction;
            }
        }
    }

    private void readGungnir(DataInputStream in) throws IOException {
        int magic=in.readInt();
        if (magic!=0x474E5232 && magic!=0x474E5233) throw new IOException("Expected GNR2/3");
        Vertex[] face=new Vertex[4];
        for(int g=in.readUnsignedShort();g>0;g--) {
            int flags=in.readUnsignedByte();
            for(int i=in.readUnsignedShort();i>0;i--) {
                int material=in.readUnsignedByte();
                if((material&2)!=0) in.skipNBytes(8);
                double tone=0;
                for(int j=0;j<4;j++) {
                    face[j]=project(in.readShort()/512.,in.readShort()/512.,in.readShort()/512.);
                    tone+=((in.readInt()>>>16)&255)/1020.;
                }
                if((flags&7)!=0 && (flags&64)==0) continue;
                triangle(face[0],face[1],face[2],tone,(material&1)!=0);
                triangle(face[0],face[2],face[3],tone,(material&1)!=0);
            }
        }
    }

    private void readDaylight(DataInputStream in) throws IOException {
        if(in.readInt()!=0x444C5431) throw new IOException("Expected DLT1");
        for(int g=in.readUnsignedShort();g>0;g--) {
            int flags=in.readUnsignedByte();
            double tone=(in.readUnsignedByte()+in.readUnsignedByte()+in.readUnsignedByte())/765.;
            in.readUnsignedByte();
            Vertex[] v=new Vertex[in.readUnsignedShort()];
            int count=in.readInt();
            for(int k=0;k<v.length;k++) {
                v[k]=project(in.readFloat(),in.readFloat()-1.5,in.readFloat());
                in.skipNBytes(3);
            }
            for(int k=0;k<count;k+=3)
                triangle(v[in.readUnsignedShort()],v[in.readUnsignedShort()],v[in.readUnsignedShort()],tone,(flags&1)!=0);
        }
    }

    private static int byteValue(double v) {return (int)Math.min(255,Math.max(0,v));}

    private BufferedImage bake() {
        double[] mask = new double[N*N];
        for (int i=0;i<mask.length;i++) mask[i]=normal[i]!=0?1:0;
        for (int k=0;k<3;k++) mask=blur(mask, 11);
        BufferedImage out=new BufferedImage(N,N,BufferedImage.TYPE_INT_ARGB);
        for(int y=2;y<N-2;y++) for(int x=2;x<N-2;x++) {
            int at=y*N+x;
            if(normal[at]==0) {
                out.setRGB(x,y,(byteValue(mask[at]*200)<<24) | 0x29deff);
                continue;
            }
            boolean rim=false, edge=false;
            for(int offset : new int[]{1,-1,N,-N,2,-2,2*N,-2*N}) {
                if(normal[at+offset]==0) rim=true;
                if(normal[at]!=normal[at+offset] || depth[at]-depth[at+offset]>5) edge=true;
            }
            double stripe=.04*Math.sin(y*Math.PI/4);
            double lit=light[at]+(edge?.24:0)+(rim?.42:0)+stripe;
            int r=byteValue(9+237*Math.pow(lit,2.7));
            int g=byteValue(58+211*lit);
            int b=byteValue(130+189*lit);
            out.setRGB(x,y,(byteValue(185+lit*95)<<24)|(r<<16)|(g<<8)|b);
        }
        return out;
    }

    private static double[] blur(double[] pixels, int radius) {
        double[] dest=new double[N*N];
        for(int pass=0;pass<2;pass++) {
            for(int y=0;y<N;y++) {
                double sum=0;
                for(int x=-radius;x<N;x++) {
                    if(x+radius<N) sum+=pixels[y*N+x+radius];
                    if(x-radius>0) sum-=pixels[y*N+x-radius-1];
                    if(x>=0) dest[x*N+y]=sum/(2*radius+1);
                }
            }
            double[] swap=pixels; pixels=dest; dest=swap;
        }
        return pixels;
    }

    static BufferedImage bake(Path directory, boolean large) throws IOException {
        ModelProjection p = new ModelProjection(large?120:38);
        Path file=directory.resolve(large?"gungnir.bin.gz":"daylight.bin.gz");
        try(var in=new DataInputStream(new BufferedInputStream(new GZIPInputStream(Files.newInputStream(file))))) {
            if(large) p.readGungnir(in); else p.readDaylight(in);
        }
        return p.bake();
    }
}
