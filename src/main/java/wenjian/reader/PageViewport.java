package wenjian.reader;

/**
 * Local, document-independent reader geometry. All coordinates are relative to
 * the paper window after the caller has removed its toolbar and page margins.
 */
public final class PageViewport {
    private int frameWidth, frameHeight, pageWidth, pageHeight;
    private double left, top, zoom;
    private final double maxZoom;

    public PageViewport(int width, int height, int paperWidth, int paperHeight, double maxZoom) {
        if (!Double.isFinite(maxZoom) || maxZoom < 1) throw new IllegalArgumentException("zoom");
        this.maxZoom = maxZoom;
        resize(width, height);
        page(paperWidth, paperHeight);
    }

    /** Preserve the point under the centre of the viewport when the GUI scale changes. */
    public void resize(int width, int height) {
        if (width < 1 || height < 1) throw new IllegalArgumentException("frame size");
        double x = pageWidth == 0 ? .5 : paperX(frameWidth * .5);
        double y = pageHeight == 0 ? .5 : paperY(frameHeight * .5);
        frameWidth = width;
        frameHeight = height;
        if (pageWidth != 0) pin(x, y, width * .5, height * .5);
    }

    public void page(int width, int height) {
        if (width < 1 || height < 1) throw new IllegalArgumentException("page size");
        pageWidth = width;
        pageHeight = height;
        fit();
    }

    private double fitScale() {
        return Math.min(frameWidth / (double) pageWidth, frameHeight / (double) pageHeight);
    }

    public void fit() {
        zoom = 1;
        pin(.5, .5, frameWidth * .5, frameHeight * .5);
    }

    public void fitWidth() {
        zoom = Math.min(maxZoom, frameWidth / (pageWidth * fitScale()));
        pin(.5, 0, frameWidth * .5, 0);
    }

    public double left() { return left; }
    public double top() { return top; }
    public double width() { return pageWidth * fitScale() * zoom; }
    public double height() { return pageHeight * fitScale() * zoom; }
    public double zoom() { return zoom; }
    public double paperX(double x) { return (x - left) / width(); }
    public double paperY(double y) { return (y - top) / height(); }

    private static double limit(double offset, double size, int frame) {
        return size <= frame ? (frame - size) / 2 : Math.max(frame - size, Math.min(0, offset));
    }

    private void pin(double paperX, double paperY, double screenX, double screenY) {
        left = limit(screenX - paperX * width(), width(), frameWidth);
        top = limit(screenY - paperY * height(), height(), frameHeight);
    }

    public void wheel(double x, double y, double steps) {
        if (!(x >= 0 && x <= frameWidth && y >= 0 && y <= frameHeight) || !Double.isFinite(steps)) return;
        double u = Math.max(0,Math.min(paperX(x),1)), v = Math.max(0,Math.min(paperY(y),1));
        zoom = Math.max(1,Math.min(zoom * Math.pow(1.25, steps),maxZoom));
        pin(u, v, x, y);
    }

    public void drag(double dx, double dy) {
        if (!Double.isFinite(dx) || !Double.isFinite(dy)) return;
        left = limit(left + dx, width(), frameWidth);
        top = limit(top + dy, height(), frameHeight);
    }
}
