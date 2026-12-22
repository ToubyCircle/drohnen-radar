package de.drohnenradar;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Point;
import android.os.SystemClock;
import android.view.MotionEvent;

import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;
import org.osmdroid.views.Projection;
import org.osmdroid.views.overlay.Overlay;

import java.util.function.Consumer;

/** Zeichnet Drohnen, Flugspuren, Piloten und den eigenen Standort. */
final class DroneOverlay extends Overlay {
    private final float dp;
    private final int drone, pilot, surface, text, muted, me = 0xFF1A8F4C;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), stroke = new Paint(Paint.ANTI_ALIAS_FLAG), label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final DashPathEffect dash;
    private final Path path = new Path();
    private final Point p = new Point(), q = new Point();
    private final GeoPoint geo = new GeoPoint(0.0, 0.0);
    private final Consumer<Drone> onTap;
    Drone selected;

    DroneOverlay(Context c, Consumer<Drone> onTap) {
        this.onTap = onTap;
        dp = c.getResources().getDisplayMetrics().density;
        drone = c.getColor(R.color.drone);
        pilot = c.getColor(R.color.pilot);
        surface = c.getColor(R.color.surface);
        text = c.getColor(R.color.text);
        muted = c.getColor(R.color.muted);
        dash = new DashPathEffect(new float[]{6 * dp, 5 * dp}, 0);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        label.setTextSize(13 * c.getResources().getDisplayMetrics().scaledDensity);
        label.setTextAlign(Paint.Align.CENTER);
        label.setFakeBoldText(true);
    }

    private Point at(Projection pr, double lat, double lon, Point out) {
        geo.setCoords(lat, lon);
        return pr.toPixels(geo, out);
    }

    @Override public void draw(Canvas c, Projection pr) {
        long now = SystemClock.elapsedRealtime();
        if (Radar.I.knowsMe()) {
            at(pr, Radar.I.myLat, Radar.I.myLon, p);
            disc(c, 8, me);
        }
        for (int i = Radar.I.drones.size() - 1; i >= 0; i--) if (Radar.I.drones.get(i) != selected) draw(c, pr, Radar.I.drones.get(i), now);
        if (selected != null && Radar.I.drones.contains(selected)) draw(c, pr, selected, now);
    }

    private void draw(Canvas c, Projection pr, Drone d, long now) {
        boolean stale = d.stale(now), chosen = d == selected;
        int colour = stale ? muted : drone;
        if (d.trail.size() > 1) {
            path.rewind();
            for (int i = 0; i < d.trail.size(); i++) {
                double[] t = d.trail.get(i);
                at(pr, t[0], t[1], q);
                if (i == 0) path.moveTo(q.x, q.y); else path.lineTo(q.x, q.y);
            }
            stroke.setPathEffect(null);
            line(c, path, colour, chosen ? 4 : 2.5f, chosen ? 230 : 130);
        }
        if (d.hasPilot()) {
            at(pr, d.pilotLat, d.pilotLon, p);
            if (d.hasPosition()) {
                at(pr, d.lat, d.lon, q);
                path.rewind();
                path.moveTo(p.x, p.y);
                path.lineTo(q.x, q.y);
                stroke.setPathEffect(dash);
                line(c, path, stale ? muted : pilot, 2, chosen ? 255 : 120);
                stroke.setPathEffect(null);
            }
            disc(c, 12, stale ? muted : pilot);
            fill.setColor(surface);
            if (d.pilotKind == 0) c.drawRect(p.x - 4 * dp, p.y - 4 * dp, p.x + 4 * dp, p.y + 4 * dp, fill);
            else {
                c.drawCircle(p.x, p.y - 4 * dp, 3.2f * dp, fill);
                c.drawArc(p.x - 6 * dp, p.y + 0.5f * dp, p.x + 6 * dp, p.y + 13 * dp, 180, 180, true, fill);
            }
            if (chosen) caption(c, d.pilotLabel(), 27);
        }
        if (d.hasPosition()) {
            at(pr, d.lat, d.lon, p);
            disc(c, chosen ? 17 : 14, colour);
            fill.setColor(surface);
            float s = (chosen ? 1.2f : 1) * dp;
            if (Double.isNaN(d.heading)) c.drawCircle(p.x, p.y, 5 * s, fill);
            else {
                path.rewind();
                path.moveTo(0, -9 * s);
                path.lineTo(6.5f * s, 7 * s);
                path.lineTo(0, 3.5f * s);
                path.lineTo(-6.5f * s, 7 * s);
                path.close();
                c.save();
                c.translate(p.x, p.y);
                c.rotate((float) d.heading);
                c.drawPath(path, fill);
                c.restore();
            }
            caption(c, d.name() + (Double.isNaN(d.height) ? "" : " · " + Geo.metres(d.height)), chosen ? 33 : 30);
        }
    }

    private void line(Canvas c, Path path, int colour, float width, int alpha) {
        stroke.setColor(colour);
        stroke.setAlpha(alpha);
        stroke.setStrokeWidth(width * dp);
        c.drawPath(path, stroke);
    }

    private void disc(Canvas c, float radius, int colour) {
        fill.setColor(surface);
        c.drawCircle(p.x, p.y, (radius + 2) * dp, fill);
        fill.setColor(colour);
        c.drawCircle(p.x, p.y, radius * dp, fill);
    }

    private void caption(Canvas c, String s, float below) {
        label.setStyle(Paint.Style.STROKE);
        label.setStrokeWidth(4 * dp);
        label.setColor(surface);
        c.drawText(s, p.x, p.y + below * dp, label);
        label.setStyle(Paint.Style.FILL);
        label.setColor(text);
        c.drawText(s, p.x, p.y + below * dp, label);
    }

    @Override public boolean onSingleTapConfirmed(MotionEvent e, MapView map) {
        Drone hit = null;
        double nearest = 30 * dp;
        for (Drone d : Radar.I.drones) {
            if (d.hasPosition()) {
                at(map.getProjection(), d.lat, d.lon, p);
                double r = Math.hypot(p.x - e.getX(), p.y - e.getY());
                if (r < nearest) { nearest = r; hit = d; }
            }
            if (d.hasPilot()) {
                at(map.getProjection(), d.pilotLat, d.pilotLon, p);
                double r = Math.hypot(p.x - e.getX(), p.y - e.getY());
                if (r < nearest) { nearest = r; hit = d; }
            }
        }
        if (hit == null) return false;
        onTap.accept(hit);
        return true;
    }
}
