package dev.starship.client.ui;

/** Half-open bounds in scaled GUI pixels. Click targets and paint use the same rectangles. */
public record Rect(int x, int y, int w, int h) {
    public int right() { return x + w; }
    public int bottom() { return y + h; }
    public int cx() { return x + w / 2; }
    public int cy() { return y + h / 2; }

    public Rect inset(int dx, int dy) { return new Rect(x + dx, y + dy, w - 2 * dx, h - 2 * dy); }
    public Rect row(int dy, int height) { return new Rect(x, y + dy, w, height); }
    public Rect span(int dx, int width) { return new Rect(x + dx, y, width, h); }
    public Rect left(int width) { return span(0, width); }
    public Rect end(int width) { return span(w - width, width); }
    public Rect after(int offset) { return span(offset, w - offset); }

    /** Distribute every remaining pixel, including at odd screen widths. */
    public Rect column(int index, int count, int gap) {
        int width = w + gap;
        int start = width * index / count;
        return span(start, width * (index + 1) / count - start - gap);
    }
}
