import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * Turns the delivered brand artwork (rounded tile, light speech bubbles over an open
 * book, sitting on a white page with a faint light halo) into Android launcher resources.
 *
 * Steps: anchor on the tile fill, crop to it, flood the page colour away from the border so the
 * tile keeps its own antialiased rounded corners while enclosed white shapes (bubbles, book) stay
 * intact, then emit every density.
 *
 *   mipmap-*dpi/ic_launcher.png             legacy icon, transparent outside the tile
 *   mipmap-*dpi/ic_launcher_foreground.png  adaptive layer, brand colour behind the tile so the
 *                                           launcher mask never cuts into a transparent corner
 *   drawable-nodpi/logo_mark.png            mark shown on the startup screen
 *
 * Usage: java tools/BrandIcon.java <source.png> <resDir> [reportFile]
 */
public class BrandIcon {
    public static void main(String[] args) throws Exception {
        if (args.length < 2) throw new IllegalArgumentException("usage: BrandIcon <source.png> <resDir> [report]");
        BufferedImage image = ImageIO.read(new File(args[0]));
        if (image == null) throw new IllegalStateException("not an image: " + args[0]);
        File res = new File(args[1]);

        int w = image.getWidth(), h = image.getHeight();
        int fill = dominant(image);
        int minX = w, minY = h, maxX = -1, maxY = -1;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (near(image.getRGB(x, y), fill, 60)) {
                    if (x < minX) minX = x;
                    if (y < minY) minY = y;
                    if (x > maxX) maxX = x;
                    if (y > maxY) maxY = y;
                }
            }
        }
        if (maxX < 0) throw new IllegalStateException("empty artwork");
        // Keep the crop square: the tile is square and must not be squashed.
        int side = Math.max(maxX - minX + 1, maxY - minY + 1);
        int cx = (minX + maxX + 1) / 2, cy = (minY + maxY + 1) / 2;
        int left = Math.max(0, Math.min(w - side, cx - side / 2));
        int top = Math.max(0, Math.min(h - side, cy - side / 2));

        BufferedImage tile = new BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = tile.createGraphics();
        g.drawImage(image, 0, 0, side, side, left, top, left + side, top + side, null);
        g.dispose();
        int cleared = clearPage(tile);
        // One pixel of the tile edge is blended with the page colour; on the adaptive layer that
        // blend would read as a light halo against the green background, so pull the edge in.
        erode(tile, 2);

        write(scale(tile, 48, 0), new File(res, "mipmap-mdpi/ic_launcher.png"));
        write(scale(tile, 72, 0), new File(res, "mipmap-hdpi/ic_launcher.png"));
        write(scale(tile, 96, 0), new File(res, "mipmap-xhdpi/ic_launcher.png"));
        write(scale(tile, 144, 0), new File(res, "mipmap-xxhdpi/ic_launcher.png"));
        write(scale(tile, 192, 0), new File(res, "mipmap-xxxhdpi/ic_launcher.png"));

        write(scale(tile, 108, fill), new File(res, "mipmap-mdpi/ic_launcher_foreground.png"));
        write(scale(tile, 162, fill), new File(res, "mipmap-hdpi/ic_launcher_foreground.png"));
        write(scale(tile, 216, fill), new File(res, "mipmap-xhdpi/ic_launcher_foreground.png"));
        write(scale(tile, 324, fill), new File(res, "mipmap-xxhdpi/ic_launcher_foreground.png"));
        write(scale(tile, 432, fill), new File(res, "mipmap-xxxhdpi/ic_launcher_foreground.png"));

        write(mono(tile, 108, fill), new File(res, "mipmap-mdpi/ic_launcher_monochrome.png"));
        write(mono(tile, 162, fill), new File(res, "mipmap-hdpi/ic_launcher_monochrome.png"));
        write(mono(tile, 216, fill), new File(res, "mipmap-xhdpi/ic_launcher_monochrome.png"));
        write(mono(tile, 324, fill), new File(res, "mipmap-xxhdpi/ic_launcher_monochrome.png"));
        write(mono(tile, 432, fill), new File(res, "mipmap-xxxhdpi/ic_launcher_monochrome.png"));

        write(scale(tile, 384, 0), new File(res, "drawable-nodpi/logo_mark.png"));

        String report = "source=" + w + "x" + h + " crop=" + side + "@" + left + "," + top
                + " cleared=" + cleared + "px fill=" + String.format("#%06X", fill & 0xFFFFFF);
        System.out.println(report);
        if (args.length > 2) java.nio.file.Files.write(new File(args[2]).toPath(), report.getBytes("UTF-8"));
    }

    private static boolean near(int argb, int other, int tolerance) {
        int dr = Math.abs(((argb >> 16) & 0xFF) - ((other >> 16) & 0xFF));
        int dg = Math.abs(((argb >> 8) & 0xFF) - ((other >> 8) & 0xFF));
        int db = Math.abs((argb & 0xFF) - (other & 0xFF));
        return dr + dg + db <= tolerance;
    }

    /** The tile fill: the most common saturated colour, so the white page never wins. */
    private static int dominant(BufferedImage image) {
        java.util.HashMap<Integer, Integer> counts = new java.util.HashMap<>();
        for (int y = 0; y < image.getHeight(); y += 3) {
            for (int x = 0; x < image.getWidth(); x += 3) {
                int p = image.getRGB(x, y);
                int r = (p >> 16) & 0xFF, g = (p >> 8) & 0xFF, b = p & 0xFF;
                int max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
                if (max - min < 40) continue; // skip the white page and its halo
                counts.merge(((r >> 3) << 10) | ((g >> 3) << 5) | (b >> 3), 1, Integer::sum);
            }
        }
        int best = 0, bestCount = -1;
        for (java.util.Map.Entry<Integer, Integer> e : counts.entrySet()) {
            if (e.getValue() > bestCount) { bestCount = e.getValue(); best = e.getKey(); }
        }
        // Average the winning bucket so the fill is the artwork's exact green, not a quantised step.
        long sr = 0, sg = 0, sb = 0, n = 0;
        for (int y = 0; y < image.getHeight(); y += 2) {
            for (int x = 0; x < image.getWidth(); x += 2) {
                int p = image.getRGB(x, y);
                int r = (p >> 16) & 0xFF, g = (p >> 8) & 0xFF, b = p & 0xFF;
                if ((((r >> 3) << 10) | ((g >> 3) << 5) | (b >> 3)) == best) { sr += r; sg += g; sb += b; n++; }
            }
        }
        if (n == 0) return 0xFF000000 | best;
        return 0xFF000000 | ((int) (sr / n) << 16) | ((int) (sg / n) << 8) | (int) (sb / n);
    }

    /**
     * Makes the page colour transparent by flooding inward from the border. Enclosed light shapes
     * (the speech bubbles, the pages of the book) never connect to the border, so they survive.
     */
    private static int clearPage(BufferedImage tile) {
        int size = tile.getWidth();
        boolean[] seen = new boolean[size * size];
        java.util.ArrayDeque<int[]> queue = new java.util.ArrayDeque<>();
        for (int i = 0; i < size; i++) {
            queue.add(new int[]{i, 0});
            queue.add(new int[]{i, size - 1});
            queue.add(new int[]{0, i});
            queue.add(new int[]{size - 1, i});
        }
        int cleared = 0;
        while (!queue.isEmpty()) {
            int[] p = queue.poll();
            int x = p[0], y = p[1];
            if (x < 0 || y < 0 || x >= size || y >= size) continue;
            int idx = y * size + x;
            if (seen[idx]) continue;
            int argb = tile.getRGB(x, y);
            int r = (argb >> 16) & 0xFF, gg = (argb >> 8) & 0xFF, b = argb & 0xFF;
            if (Math.min(r, Math.min(gg, b)) < 232) continue; // not page colour: stop here
            seen[idx] = true;
            tile.setRGB(x, y, argb & 0x00FFFFFF);
            cleared++;
            queue.add(new int[]{x + 1, y});
            queue.add(new int[]{x - 1, y});
            queue.add(new int[]{x, y + 1});
            queue.add(new int[]{x, y - 1});
        }
        return cleared;
    }

    /**
     * How much of the 108dp adaptive canvas the artwork may take. The mark in the delivered file
     * spans 74% of the tile, but the launcher only guarantees the centre 66/108 (61%) safe zone, so
     * an unscaled mark looks oversized and gets clipped by the mask. 0.75 brings the mark to ~56%
     * of the canvas, comfortably inside the safe zone and visually in line with other icons.
     */
    private static final double MARK_SCALE = 0.75;

    /**
     * Themed-icon layer: the light artwork (bubbles + book) as a single-colour silhouette, which
     * the system tints itself. The threshold follows the tile luminance so a bright blue
     * background does not become part of the silhouette. The original green threshold is kept.
     */
    private static BufferedImage mono(BufferedImage tile, int size, int fill) {
        BufferedImage src = halve(tile, size);
        int sw = src.getWidth();
        BufferedImage out = new BufferedImage(sw, sw, BufferedImage.TYPE_INT_ARGB);
        int fillLuma = (int) (0.299 * ((fill >> 16) & 0xFF) + 0.587 * ((fill >> 8) & 0xFF)
                + 0.114 * (fill & 0xFF));
        int cutoff = Math.max(110, Math.min(200, fillLuma + 25));
        for (int y = 0; y < sw; y++) {
            for (int x = 0; x < sw; x++) {
                int p = src.getRGB(x, y);
                int luma = (int) (0.299 * ((p >> 16) & 0xFF) + 0.587 * ((p >> 8) & 0xFF) + 0.114 * (p & 0xFF));
                int a = Math.max(0, Math.min(255, (luma - cutoff) * 255 / (230 - cutoff)))
                        * ((p >>> 24) & 0xFF) / 255;
                out.setRGB(x, y, (a << 24) | 0xFFFFFF);
            }
        }
        BufferedImage scaled = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = scaled.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        int sub = (int) Math.round(size * MARK_SCALE), off = (size - sub) / 2;
        g.drawImage(out, off, off, sub, sub, null);
        g.dispose();
        return scaled;
    }

    /** Shrinks opacity by radius pixels, which removes the blended rim left by the page. */
    private static void erode(BufferedImage tile, int radius) {
        int size = tile.getWidth();
        int[] alpha = new int[size * size];
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) alpha[y * size + x] = tile.getRGB(x, y) >>> 24;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                int min = 255;
                for (int dy = -radius; dy <= radius && min > 0; dy++) {
                    int ny = y + dy;
                    if (ny < 0 || ny >= size) { min = 0; break; }
                    for (int dx = -radius; dx <= radius; dx++) {
                        int nx = x + dx;
                        if (nx < 0 || nx >= size) { min = 0; break; }
                        min = Math.min(min, alpha[ny * size + nx]);
                    }
                }
                if (min != (tile.getRGB(x, y) >>> 24)) tile.setRGB(x, y, (tile.getRGB(x, y) & 0x00FFFFFF) | (min << 24));
            }
        }
    }

    /** Progressive halving keeps small launcher sizes crisp instead of aliased. */
    private static BufferedImage halve(BufferedImage src, int target) {
        BufferedImage cur = src;
        while (cur.getWidth() / 2 >= target) {
            int n = cur.getWidth() / 2;
            BufferedImage next = new BufferedImage(n, n, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = next.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(cur, 0, 0, n, n, null);
            g.dispose();
            cur = next;
        }
        return cur;
    }

    /**
     * Scales the tile to size x size. A fill of 0 keeps the outside transparent; any other fill
     * paints the brand colour behind the tile, which is what the adaptive layer needs because the
     * launcher mask crops its corners.
     */
    private static BufferedImage scale(BufferedImage tile, int size, int fill) {
        if ((fill >>> 24) == 0) {
            BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = out.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(halve(tile, size), 0, 0, size, size, null);
            g.dispose();
            return out;
        }
        BufferedImage layer = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = layer.createGraphics();
        g.setColor(new Color(fill, true));
        g.fillRect(0, 0, size, size);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        // Brand green covers the whole canvas, the tile itself is inset so the mark lands inside
        // the launcher's safe zone. The inset edge is the same green, so no seam is visible.
        int sub = (int) Math.round(size * MARK_SCALE), off = (size - sub) / 2;
        g.drawImage(halve(tile, sub), off, off, sub, sub, null);
        g.dispose();
        return layer;
    }

    private static void write(BufferedImage img, File file) throws Exception {
        File dir = file.getParentFile();
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IllegalStateException("cannot create " + dir);
        ImageIO.write(img, "png", file);
    }
}
