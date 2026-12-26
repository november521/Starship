package dev.starship.client.ui;

import static dev.starship.client.ui.Console.*;

import net.minecraft.network.chat.Component;

/** Shared HUD surfaces. Only draw above the forward view or just below the reticle. */
public final class FlightStrip {
    private static final String[] CARDINAL = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};

    private static final int TICKS=33;
    private static final float[] X=new float[TICKS], Y=new float[TICKS];
    static {
        for(int i=0;i<TICKS;i++) {
            double a=Math.toRadians(135+270.*i/(TICKS-1));
            X[i]=(float)Math.cos(a);
            Y[i]=(float)Math.sin(a);
        }
    }

    public static Rect top(int width) {
        int w = Math.min(254, Math.max(222, width / 2));
        w -= w % 2;
        return new Rect((width - w) / 2, 6, w, 32);
    }

    public static void glass(Console ui, Rect r, int accent) {
        ui.round(r,11,0x9f99eaff,0x703384bf);
        ui.round(r.inset(1,1),10,0xf508476a,0xf5052247);
        ui.art(r.x()+8,r.y()-2,r.w()-16,5,0,448,448,64,accent);
    }

    public static void prompt(Console ui, Component value, int width, int top, int accent, Glyph glyph) {
        int half = Math.min(width / 2 - 6, (ui.font.width(value) + 33) / 2);
        Rect area = new Rect(width / 2 - half, top, half * 2, 18);
        ui.round(area,9,accent);
        ui.round(area.inset(1,1),8,0xf009436c,0xf3052a4e);
        ui.icon(glyph,area.x()+10,area.cy(),12,accent);
        ui.center(value,area.inset(6,0).after(12),WHITE);
    }

    public static void instruments(Console ui, Rect bar, int heading, int speed, double altitude, int climb, Component label) {
        glass(ui, bar, CYAN);
        int wing = (bar.w() - 95) / 2;
        int cx = bar.x() + 18, cy = bar.cy();
        var left = bar.left(wing).after(32);
        var right = bar.end(wing).inset(5,0);
        var middle = bar.inset(wing,0);
        ui.disc(cx, cy, 13.7f, 0xd1052d51);
        int lit = Math.min(TICKS, Math.round(Math.abs(speed) * (TICKS-1) / 256f) + 1);
        for (int i = 0; i < TICKS; i++) {
            int color = i < lit ? (speed < 0 ? AMBER : TEAL) : 0x9f62bce4;
            float r = i < lit || i % 4 == 0 ? 10.5f : 11.6f;
            ui.line(cx+X[i]*r,cy+Y[i]*r,cx+X[i]*13.3f,cy+Y[i]*13.3f,1.1f,color);
        }
        ui.digits(Integer.toString(speed), new Rect(cx-10,cy-5,20,10), WHITE, 9,.5f);
        ui.fill(middle.x(),bar.y()+6,.6f,bar.h()-12,EDGE);
        ui.fill(middle.right(),bar.y()+6,.6f,bar.h()-12,EDGE);
        for (int offset = -40+Math.floorMod(-heading,5); offset<=40; offset+=5) {
            int angle = Math.floorMod(heading+offset,360);
            if (Math.abs(offset)<2) continue;
            int tick = angle%45==0?7:angle%15==0?5:3;
            ui.fill(bar.cx()+offset,bar.bottom()-6-tick,.9f,tick,tick==7?WHITE:0xaf8ed6ec);
        }
        ui.glow(bar.cx(),bar.bottom()-7,26,13,Glow.WAYPOINT);
        ui.icon(Glyph.ARROW,bar.cx(),bar.bottom()-8,7,AMBER);
        ui.digits(RoutePreview.degrees(heading)+" "+CARDINAL[(heading+22)/45%8], middle.row(3,12), WHITE,10,.5f);
        ui.digits("Y "+RoutePreview.decimal(altitude),right.row(3,12),WHITE,8.4f,.5f);
        ui.digits("m/s", left.row(16,12), WHITE, 7.4f, .5f);
        ui.digits((climb>0?"+":"")+climb+" m/s", right.row(16,12), CYAN, 7.4f, .5f);
        ui.center(label, left.row(4,12).inset(2,0), CYAN);
    }

    public static void status(Console ui, Rect area, Component mode, Component detail, Component stop, int accent) {
        ui.round(area,8,0xeb07395e,0xe9052343);
        ui.disc(area.x()+7,area.cy(),2.3f,accent);
        var content = area.inset(6, 0).after(7);
        int lead = Math.min(ui.font.width(mode), content.w() * 2 / 5);
        int tail = Math.min(ui.font.width(stop), content.w() / 4);
        ui.left(mode, content.left(lead), accent);
        ui.center(detail, content.span(lead + 5, content.w() - lead - tail - 10), WHITE);
        ui.right(stop, content.end(tail), MUTED);
    }

    /** A distance scale inside the lower border, below the text baseline. */
    public static void course(Console ui, Rect area, float fraction, int accent) {
        if (fraction < 0) return;
        float left = area.x() + 11, width = area.w() - 22;
        float y = area.bottom() - 1.5f;
        float x = left + width * fraction;
        ui.fill(left, y - .4f, width, .8f, 0x705aafd9);
        ui.fill(left, y - .5f, x - left, 1, accent);
        for (int i = 1; i < 4; i++)
            ui.fill(left + width * .25f * i - .5f, y - 1.3f, 1, 1.9f, 0xb0bcefff);
        ui.glow(x, y, 20, 6, Glow.WAYPOINT);
        ui.disc(x, y, 1.55f, WHITE);
    }

    private FlightStrip() {}
}
