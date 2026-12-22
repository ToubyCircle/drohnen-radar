package de.drohnenradar;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Point;
import android.view.MotionEvent;

import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;
import org.osmdroid.views.Projection;
import org.osmdroid.views.overlay.Overlay;

import java.util.function.Consumer;

/** Zeichnet die Flugzonen halbdurchsichtig unter die Drohnen. */
final class ZoneOverlay extends Overlay {
    static final double MIN_ZOOM = 8;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Point middle = new Point();
    private final Consumer<GeoPoint> onTap;
    private final int air, nature;
    private final float dp;

    ZoneOverlay(Context c, Consumer<GeoPoint> onTap) {
        this.onTap = onTap;
        dp = c.getResources().getDisplayMetrics().density;
        air = c.getColor(R.color.zone_air);
        nature = c.getColor(R.color.zone_nature);
        line.setStyle(Paint.Style.STROKE);
        path.setFillType(Path.FillType.EVEN_ODD);
    }

    @Override public void draw(Canvas c, Projection pr) {
        if (!isEnabled() || pr.getZoomLevel() < MIN_ZOOM) return;
        GeoPoint centre = pr.getCurrentCenter();
        pr.toPixels(centre, middle);
        double size = pr.getWorldMapSize(), cx = Geo.x(centre.getLongitude()), cy = Geo.y(centre.getLatitude());
        double w = pr.getWidth() / size * 0.6, h = pr.getHeight() / size * 0.6;
        Zones.inside(cx - w, cy - h, cx + w, cy + h, z -> {
            double shift = Math.round(cx - (z.left + z.right) / 2); // jenseits der Datumsgrenze
            if (z.right + shift < cx - w || z.left + shift > cx + w || z.bottom < cy - h || z.top > cy + h) return;
            if ((z.right - z.left) * size < 3 && (z.bottom - z.top) * size < 3) return;
            path.rewind();
            if (z.rings.length == 0) path.addCircle(px(z.x + shift, cx, size, middle.x), px(z.y, cy, size, middle.y), (float) (z.radiusUnits() * size), Path.Direction.CW);
            else for (double[] r : z.rings) {
                float lastX = 0, lastY = 0;
                for (int i = 0; i < r.length; i += 2) {
                    float x = px(r[i] + shift, cx, size, middle.x), y = px(r[i + 1], cy, size, middle.y);
                    if (i == 0) path.moveTo(x, y);
                    else if (Math.abs(x - lastX) + Math.abs(y - lastY) < 2) continue; // feiner als sichtbar
                    else path.lineTo(x, y);
                    lastX = x;
                    lastY = y;
                }
                path.close();
            }
            int colour = z.kind == Zone.NATUR ? nature : air;
            fill.setColor(colour);
            fill.setAlpha(z.kind == Zone.VERBOTEN ? 90 : z.kind == Zone.FLUGPLATZ ? 32 : 50);
            line.setColor(colour);
            line.setAlpha(200);
            line.setStrokeWidth((z.kind == Zone.VERBOTEN ? 2.5f : 1.5f) * dp);
            c.drawPath(path, fill);
            c.drawPath(path, line);
        });
    }

    private static float px(double at, double centre, double size, int middle) { return (float) ((at - centre) * size + middle); }

    @Override public boolean onSingleTapConfirmed(MotionEvent e, MapView map) {
        if (!isEnabled() || map.getZoomLevelDouble() < MIN_ZOOM) return false;
        onTap.accept((GeoPoint) map.getProjection().fromPixels((int) e.getX(), (int) e.getY()));
        return true;
    }
}
