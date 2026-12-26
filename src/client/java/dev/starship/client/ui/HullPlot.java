package dev.starship.client.ui;

import static dev.starship.client.ui.Console.*;

import dev.starship.cabin.CabinPlan;
import dev.starship.cabin.GungnirDeck;
import dev.starship.core.design.DaylightSpec;
import dev.starship.core.design.GungnirSpec;
import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Point;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;

/** The upper projection is decorative. The bow-right plan below it is sampled from the real hull. */
public final class HullPlot {
    private record Run(int x, int y, int width, int color) {}
    private final List<Run> rows = new ArrayList<>();
    private final Rect chart;
    private final double scale;
    private final boolean gungnir;

    public HullPlot(Rect box, CabinPlan plan) {
        gungnir=plan==CabinPlan.GUNGNIR;
        var hull=(gungnir?GungnirSpec.INSTANCE:DaylightSpec.INSTANCE).hull();
        var roof=plan.roof();
        int w=box.w()-10;
        scale=(w-8)/(hull.maxZ()-hull.minZ());
        int h=(int)Math.ceil((hull.maxX()-hull.minX())*scale)+6;
        chart=box.inset(5,0).row(box.h()-h-21,h);
        for(int y=chart.y();y<chart.bottom();y++){
            int color=0, start=0;
            for(int x=chart.x();x<=chart.right();x++){
                double forward=(x+.5-chart.cx())/scale, port=(chart.cy()-y-.5)/scale;
                double top=gungnir ? roof.height(GungnirDeck.ORIGIN.x()-forward,GungnirDeck.ORIGIN.z()+port)
                        : roof.height(port,forward);
                int next = !Double.isFinite(top) || x==chart.right() ? 0 : shade(top);
                if (next!=color) {
                    if (color!=0) rows.add(new Run(start,y,x-start,color));
                    start=x;
                    color=next;
                }
            }
        }
    }

    private int shade(double height) {
        double f=gungnir?(height-GungnirDeck.ORIGIN.y())/14:height/6;
        return f<0?0xff337fba:f<.25?0xff4fa4d0:f<.55?0xff79cdf4:f<.72?0xffadeaff:WHITE;
    }

    // Deck plans have +Z forward and +X to port, independent of the ship's world rotation.
    private void deckArea(Console ui, Box b, int color) {
        ui.fill((float)(chart.cx() + b.minZ() * scale), (float)(chart.cy() - b.maxX() * scale),
                (float)((b.maxZ() - b.minZ()) * scale), (float)((b.maxX() - b.minX()) * scale), color);
    }

    public void draw(Console ui, Rect box, Point feet, Component location) {
        CoursePlot.backdrop(ui, box);
        int x = box.cx(), top = box.y(), space = chart.y() - top - 3, y = top + space / 2;
        int size = Math.min(box.w() + 4, space + 6);
        y -= Math.max(0, (size - space) / 2 + 4);
        ui.soft(x-size*.53f, y+size*.19f, size*1.06f, size*.34f, 560,256,256,256);
        ui.soft(x-size*.48f, y-size*.26f, size*.96f, size*.61f, 448,128,112,374);
        ui.glow(x, y, size*1.3f, size, Glow.BACKDROP);
        ui.soft(x-size*.5f, y-size*.56f, size, size, gungnir ? 0 : 384, 512,384,384);
        ui.round(chart, 6, 0x8a052e5d);
        ui.fill(chart.x()+3, chart.cy(), chart.w()-6, .55f, 0x7766ddff);
        for (Run r : rows) ui.fill(r.x, r.y, r.width, 1, r.color);
        int room = gungnir ? GungnirDeck.room(feet) : 0;
        if (room >= 0) {
            var deck = (gungnir ? GungnirSpec.INSTANCE : DaylightSpec.INSTANCE).decks().get(room);
            deckArea(ui, deck.walkingArea(), 0xff155688);
            deckArea(ui, deck.aisle(), 0xff388fbc);
            for (Box item : deck.furniture()) deckArea(ui, item, 0xff92e4ff);
        }
        double forward= gungnir ? GungnirDeck.ORIGIN.x()-feet.x() : feet.z();
        double port= gungnir ? feet.z()-GungnirDeck.ORIGIN.z() : feet.x();
        float px=(float)(chart.cx()+forward*scale), py=(float)(chart.cy()-port*scale);
        CoursePlot.beacon(ui,px,py,AMBER);
        ui.center(location,box.row(box.h()-19,17),WHITE);
    }
}
