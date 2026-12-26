package dev.starship.client;

import static dev.starship.client.NavClient.text;
import static dev.starship.client.ui.Console.*;
import static dev.starship.client.ui.ConsoleButton.Kind.*;
import static dev.starship.client.ui.RoutePreview.decimal;

import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.NavIntent;
import dev.starship.cabin.NavIntent.Action;
import dev.starship.cabin.NavIntent.Target;
import dev.starship.cabin.NavMode;
import dev.starship.cabin.Waypoint;
import dev.starship.client.ui.Console;
import dev.starship.client.ui.ConsoleButton;
import dev.starship.client.ui.ConsoleField;
import dev.starship.client.ui.Glyph;
import dev.starship.client.ui.CoursePlot;
import dev.starship.client.ui.Rect;
import dev.starship.client.ui.RoutePreview;
import dev.starship.cruise.CruiseCourse;
import dev.starship.platform.FlightSurvey;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/** One non-pausing confirmation surface. Widgets edit a draft; only explicit actions send packets. */
final class NavigationScreen extends BridgeScreen {
    private static final int[] SPEEDS = {CruiseCourse.SLOW, CruiseCourse.FAST, CruiseCourse.HIGH};
    private static final int[] RANGES = {1024, 4096, 16384};
    private final int session, epoch, leg;
    private final boolean highAvailable;
    private final ConsoleButton[] speeds = new ConsoleButton[SPEEDS.length];
    private Target tab;
    private String distance = "4096", x, z, name = "";
    private int speed, index, wait, deleteTicks;
    private boolean automatic, selectingNew;
    private ConsoleButton cruise, jump, save, rename, delete, auto;
    private List<Waypoint> book;
    private RoutePreview preview;
    private final Component deleteLabel = text("delete");

    NavigationScreen(CabinEntity ship, Page page) {
        super(ship, text("title"));
        tab = page.target;
        highAvailable = FlightSurvey.supported(ship.level());
        speed = ship.highReady() ? CruiseCourse.HIGH : CruiseCourse.FAST;
        session = ship.session(Minecraft.getInstance().player);
        epoch = ship.epoch();
        leg = ship.leg();
        book = ship.pilotBook();
        if (tab == Target.MARK && point() != null) name = point().name();
        x = decimal(ship.getX());
        z = decimal(ship.getZ());
    }

    private Waypoint point() { return book.isEmpty() ? null : book.get(index); }

    private void select(Page page) {
        tab = page.target;
        if (tab == Target.MARK && point() != null && name.isBlank()) name = point().name();
        deleteTicks = 0;
    }

    @Override void switchPage(Page page) {
        if (!valid()) return;
        if (page == Page.SHIP) {
            deleteTicks = 0;
            minecraft.setScreen(new CabinPanel(ship, this));
        } else {
            select(page);
            rebuildWidgets();
        }
    }

    boolean reopen(Page page) {
        if (!valid()) return false;
        select(page);
        minecraft.setScreen(this);
        return true;
    }

    private ConsoleField field(Rect r, String id, String value, Consumer<String> update) {
        var box = new ConsoleField(font, r, text(id));
        box.setMaxLength(id.equals("name") ? Waypoint.LENGTH : 14);
        if (!id.equals("name")) box.setFilter(s -> s.matches("-?[0-9]*([.][0-9]*)?"));
        box.setValue(value);
        box.setResponder(s -> {
            update.accept(s);
            deleteTicks = 0;
            // An edit and a click can land in the same tick.
            refresh();
        });
        return addRenderableWidget(box);
    }

    @Override protected void init() {
        shell(tab, true);
        var area = layout.editor();
        var fields = area.row(21, 21);
        switch (tab) {
            case AHEAD -> {
                var input = field(fields.column(0, 2, 8), "distance", distance, s -> distance = s);
                for (int i = 0; i < RANGES.length; i++) {
                    String preset = Integer.toString(RANGES[i]);
                    button("range." + preset, fields.column(1, 2, 8).column(i, RANGES.length, 3),
                            Component.literal(preset), REGULAR, b -> input.setValue(preset));
                }
            }
            case POSITION -> {
                field(fields.column(0, 2, 8), "coord_x", x, s -> x = s);
                field(fields.column(1, 2, 8), "coord_z", z, s -> z = s);
            }
            case MARK -> initBook(area);
            case OPEN -> throw new IllegalStateException("Open cruise has no destination editor");
        }
        var row = layout.speeds();
        int split = Math.max(124, row.w() * 55 / 100);
        for (int i = 0; i < SPEEDS.length; i++) {
            int limit = SPEEDS[i];
            var key = button("speed." + limit, row.left(split).column(i, SPEEDS.length, 2),
                    Component.literal(limit + " m/s"), SPEED, b -> {
                        speed = limit;
                        refresh();
                    });
            boolean high = limit == CruiseCourse.HIGH;
            key.active = !high || highAvailable;
            key.hint(!high ? text("speed_hint") : !highAvailable ? text("high_unavailable")
                    : text("high_hint", ClientEvents.BRAKE.getTranslatedKeyMessage()));
            speeds[i] = key;
        }
        auto = button("auto", row.after(split + 5), autopilot(), TOGGLE, b -> {
            automatic = !automatic;
            b.setMessage(autopilot());
            auto.select(automatic);
        });
        auto.select(automatic);
        auto.hint(text("auto_hint"));
        cruise = button("engage", layout.actions().column(0, 2, 5), text("engage"), PRIMARY, b -> launch(Action.CRUISE));
        jump = button("confirm", layout.actions().column(1, 2, 5), text("confirm"), JUMP, b -> launch(Action.JUMP));
        cruise.icon(Glyph.CRUISE);
        jump.icon(Glyph.WARP);
        refresh();
    }

    private Component autopilot() { return text(automatic ? "auto_on" : "auto_off"); }

    private void initBook(Rect area) {
        var pager = area.row(0, 19);
        var previous = button("previous", pager.left(21), text("previous"), ICON, b -> choose(-1)).icon(Glyph.PREVIOUS);
        var next = button("next", pager.end(21), text("next"), ICON, b -> choose(1)).icon(Glyph.NEXT);
        previous.hint(text("previous"));
        next.hint(text("next"));
        previous.active = next.active = book.size() > 1;
        var row = area.row(21, 21);
        var buttons = row.end(165);
        field(row.left(row.w() - buttons.w() - 5), "name", name, s -> name = s);
        save = button("save", buttons.left(65), text("save"), REGULAR, b -> edit(Action.SAVE)).icon(Glyph.ADD);
        rename = button("rename", buttons.span(68, 48), text("rename"), REGULAR, b -> edit(Action.RENAME)).icon(Glyph.EDIT);
        delete = button("delete", buttons.end(46), deleteLabel, DANGER, b -> {
            if (deleteTicks == 0) {
                deleteTicks = 60;
                delete.setMessage(text("sure"));
                delete.icon(Glyph.CHECK);
            } else edit(Action.DELETE);
        }).icon(Glyph.TRASH);
    }

    private void choose(int delta) {
        if (book.isEmpty()) return;
        index = Math.floorMod(index + delta, book.size());
        name = point().name();
        deleteTicks = 0;
        rebuildWidgets();
    }

    private void edit(Action action) {
        if (wait > 0 || !valid()) return;
        wait = 5;
        selectingNew = action == Action.SAVE;
        deleteTicks = 0;
        var mark = point();
        PacketDistributor.sendToServer(NavIntent.of(ship, minecraft.player, action, tab, 0, 0, 0, false,
                mark == null ? null : mark.id(), name));
        refresh();
    }

    private RoutePreview destination() {
        return switch (tab) {
            case AHEAD -> RoutePreview.ahead(ship.getX(), ship.getZ(), ship.bow(), distance);
            case POSITION -> RoutePreview.coordinates(ship.getX(), ship.getZ(), x, z);
            case MARK -> point() == null || !point().local(minecraft.player) ? null
                    : RoutePreview.to(ship.getX(), ship.getZ(), point().x(), point().z());
            case OPEN -> null;
        };
    }

    private void launch(Action action) {
        if (!valid()) return;
        refresh();
        if (preview == null || !(action == Action.CRUISE ? cruise : jump).active) return;
        var intent = NavIntent.of(ship, minecraft.player, action, tab,
                tab == Target.AHEAD ? preview.distance() : preview.x(), preview.z(), speed, action == Action.CRUISE && automatic,
                tab == Target.MARK ? point().id() : null, "");
        onClose();
        PacketDistributor.sendToServer(intent);
    }

    private void refresh() {
        preview = destination();
        cruise.active = preview != null && preview.cruise();
        jump.active = preview != null && preview.jump();
        for (int i = 0; i < SPEEDS.length; i++) speeds[i].select(SPEEDS[i] == speed);
        if (tab == Target.MARK) {
            save.active = wait == 0 && !name.isBlank() && book.size() < Waypoint.CAPACITY;
            rename.active = wait == 0 && !name.isBlank() && point() != null && !point().name().equals(name.strip());
            delete.active = wait == 0 && point() != null;
            if (deleteTicks == 0 && !delete.getMessage().equals(deleteLabel)) {
                delete.setMessage(deleteLabel);
                delete.icon(Glyph.TRASH);
            }
        }
    }

    private boolean valid() {
        return CabinClient.active() == ship && ship.driving(minecraft.player) && session == ship.session(minecraft.player)
                && ship.epoch() == epoch && ship.leg() == leg && ship.navigation() == NavMode.MANUAL;
    }

    @Override public void tick() {
        if (!valid()) {
            onClose();
            return;
        }
        if (deleteTicks > 0) deleteTicks--;
        if (wait > 0) wait--;
        if (ship.pilotBook() != book) {
            boolean typing = point() == null && !name.isBlank() && !selectingNew;
            book = ship.pilotBook();
            index = book.isEmpty() || selectingNew ? 0 : Math.min(book.size() - 1, index);
            selectingNew = false;
            deleteTicks = 0;
            if (tab == Target.MARK) {
                if (!typing) name = point() == null ? "" : point().name();
                rebuildWidgets();
            }
        }
        refresh();
    }

    @Override public void renderBackground(GuiGraphics g, int mx, int my, float partial) {
        var ui = new Console(g, font);
        int bow = RoutePreview.heading(ship.bow());
        frame(ui, bow, label("pilot"));
        if (layout.wide()) CoursePlot.draw(ui, layout.plot(), bow, preview);
        var here = layout.location();
        ui.round(here, 7, 0x55021c42);
        ui.icon(Glyph.PIN, here.x()+10, here.cy(), 12, CYAN);
        ui.left(Component.literal("X " + decimal(ship.getX()) + "    Y " + decimal(ship.getY())
                + "    Z " + decimal(ship.getZ())), here.inset(7,0).after(14), WHITE);
        var labels = layout.editor().row(1, 18);
        if (tab == Target.MARK) drawPoint(ui, labels.inset(25, 0));
        else {
            boolean ahead = tab == Target.AHEAD;
            ui.left(text(ahead ? "distance_m" : "coord_x"), labels.column(0, 2, 8), MUTED);
            ui.left(text(ahead ? "presets" : "coord_z"), labels.column(1, 2, 8), MUTED);
        }
        drawPreview(ui);
        var note = tab == Target.MARK && deleteTicks > 0 ? text("delete_hint")
                : tab == Target.MARK && book.size() >= Waypoint.CAPACITY ? text("book_full")
                : text("notice", ClientEvents.BRAKE.getTranslatedKeyMessage());
        ui.center(note, layout.footnote(), deleteTicks > 0 ? AMBER : MUTED);
    }

    private void drawPoint(Console ui, Rect row) {
        var p = point();
        if (p == null) {
            ui.center(text("empty"), row, MUTED);
            return;
        }
        String dimension = switch (p.dimension().toString()) {
            case "minecraft:overworld" -> text("overworld").getString();
            case "minecraft:the_nether" -> text("nether").getString();
            case "minecraft:the_end" -> text("end").getString();
            default -> p.dimension().toString();
        };
        String suffix = "Y " + decimal(p.y()) + "   " + dimension;
        int detailWidth = Math.min(row.w() / 2, font.width(suffix));
        String number = (index + 1) + "/" + book.size() + "  ";
        int room = Math.max(1, row.w() - detailWidth - font.width(number) - 8);
        String name = font.width(p.name()) <= room ? p.name() : font.plainSubstrByWidth(p.name(), room - 9) + "...";
        ui.left(Component.literal(number + name), row.left(row.w() - detailWidth - 8), WHITE);
        ui.right(Component.literal(suffix), row.end(detailWidth), p.local(minecraft.player) ? MUTED : AMBER);
    }

    private void drawPreview(Console ui) {
        var box = layout.preview();
        ui.round(box, 8, 0x7a0b739e, 0x95073f71);
        int accent = cruise.active ? CYAN : AMBER;
        ui.icon(Glyph.TARGET, box.x()+11, box.cy(), 14, accent);
        var data = box.inset(8, 0).after(15);
        if (preview == null) {
            ui.left(text(tab != Target.MARK ? "invalid" : point() == null ? "new_point" : "dimension"), data, accent);
            return;
        }
        var coords = Component.literal("X " + decimal(preview.x()) + "   Z " + decimal(preview.z()));
        String range = preview.rangeLabel() + " m" + (layout.wide() || preview.distance() == 0
                ? "" : "   " + RoutePreview.degrees(preview.bearing()));
        var top = data.row(data.h() / 2 - 15, 14);
        int tail = Math.min(data.w() / 2, range.length()*9);
        ui.left(coords, top.left(top.w() - tail - 5), WHITE);
        ui.digits(range, top.end(tail), accent, 10, 1);
        var hint = !cruise.active ? text("cruise_range") : speed == CruiseCourse.HIGH
                ? text(jump.active ? "high_level" : "high_short", decimal(Math.max(ship.cruiseAltitude(), ship.getY())))
                : !jump.active ? text("jump_range")
                : text("level");
        ui.left(hint, data.row(data.h() / 2 + 2, 12), jump.active ? MUTED : AMBER);
    }
}
