package dev.starship.client.ui;

import static dev.starship.client.ui.Console.*;

import net.minecraft.Util;
import net.minecraft.network.chat.Component;

/** A compass rose with three independent cues: north, the vessel's bow, and the selected course. */
public final class CoursePlot {
    static void backdrop(Console ui, Rect box) {
        ui.glow(box.cx(), box.cy()-9, box.w()*1.32f, box.h()*1.2f, Glow.BACKDROP);
        ui.fill(box.right()+4, box.y()+2, .65f, box.h()-4, 0x4386eaff);
    }

    static void beacon(Console ui, float x, float y, int accent) {
        float wave = (Util.getMillis() % 2400L) / 2400f;
        float radius = 3 + 5*wave;
        ui.glow(x, y, 24, 24, accent == AMBER ? Glow.WAYPOINT : Glow.WARNING);
        ui.disc(x, y, radius, accent & 0xffffff | (int)(120*(1-wave)) << 24);
        ui.disc(x, y, 4, 0xff023863);
        ui.disc(x, y, 3.35f, accent);
        ui.disc(x, y, 1.35f, WHITE);
    }

    public static void draw(Console ui, Rect box, int bow, RoutePreview target) {
        backdrop(ui, box);
        int x=box.cx(), y=box.y()+(box.h()-30)/2;
        int size=Math.min(box.w(),box.h()-45), r=size*165/448;
        ui.soft(x-size*.5f,y-size*.5f,size,size,0,0,448,448);
        ui.digits("N", new Rect(x-6, y-size/2-6, 12, 9), WHITE, 6.8f, .5f);
        boolean known=target!=null && target.distance()>0;
        int accent=!known ? MUTED : target.cruise() ? AMBER : 0xffff9585;
        if (known) {
            double a=Math.toRadians(target.bearing());
            float dx=(float)Math.sin(a), dy=-(float)Math.cos(a);
            ui.line(x+dx*7,y+dy*7,x+r*dx,y+r*dy,3.2f,0x39ffca6b);
            for (int d=10;d<r-3;d+=5) {
                ui.line(x+d*dx,y+d*dy,x+(d+3)*dx,y+(d+3)*dy,1.35f,accent);
            }
            beacon(ui,x+r*dx,y+r*dy,accent);
        }
        ui.glow(x,y,30,30,Glow.BOW);
        ui.arrow(x,y,bow,8,0xfa025489);
        ui.arrow(x,y,bow,6.5f,WHITE);
        var base=box.row(box.h()-32,30);
        ui.digits(known ? RoutePreview.degrees(target.bearing()) : "---",base.row(14,14),accent,13,.5f);
        ui.center(Component.translatable("starship.ui.destination_bearing"), base.row(0,12), MUTED);
    }

    private CoursePlot() {}
}
