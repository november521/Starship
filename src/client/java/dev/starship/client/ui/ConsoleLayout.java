package dev.starship.client.ui;

/** Geometry in logical pixels. A page rail, a projection and one live control surface share a glass enclosure. */
public record ConsoleLayout(Rect frame, Rect header, Rect rail, Rect plot, Rect main, Rect footnote, Rect actions) {
    public static ConsoleLayout fit(int width, int height) { return fit(width, height, true); }

    public static ConsoleLayout fit(int width, int height, boolean vessel) {
        int w = Math.min(538, width - 16), h = Math.min(280, height - 18);
        var frame = new Rect((width - w) / 2, (height - h) / 2, w, h);
        var inner = frame.inset(w >= 480 ? 14 : w >= 384 ? 11 : 9, 0);
        var body = inner.row(34, h - 44);
        int railWidth = !vessel ? 0 : w >= 480 ? 46 : 36;
        var rail = body.left(railWidth);
        var page = vessel ? body.after(railWidth + (w >= 480 ? 11 : 7)) : body;
        int side = vessel ? Math.min(181, page.w() - 237) : 0;
        var plot = page.left(side >= 93 ? side : 0);
        var column = plot.w() == 0 ? page : page.after(plot.w() + 10);
        return new ConsoleLayout(frame, inner.row(5, 21), rail, plot, column.row(0, body.h() - 43),
                column.row(body.h() - 41, 17), column.row(body.h() - 22, 22));
    }

    public boolean wide() { return plot.w() > 0; }
    public Rect close() { return header.end(21); }
    public Rect tab(int index, int count) {
        int start = rail.h() * index / count;
        return rail.row(start, rail.h() * (index + 1) / count - start);
    }
    public Rect location() { return main.row(0, 17); }
    public Rect editor() { return main.row(20 + (main.h() - 135) / 5, 42); }
    public Rect speeds() { return main.row(main.h() - 21, 21); }
    public Rect preview() {
        int gap = Math.max(5, (speeds().y() - editor().bottom() - 41) / 3);
        return main.row(editor().bottom() - main.y() + gap, speeds().y() - editor().bottom() - 2 * gap);
    }
}
