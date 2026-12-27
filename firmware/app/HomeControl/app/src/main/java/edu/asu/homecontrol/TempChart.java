package edu.asu.homecontrol;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;

import java.util.Collection;
import java.util.Locale;

/** Line chart of the last temperatures, with the limit as a dashed line when it is near. */
public class TempChart extends View {

    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint limitLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grid = new Paint();
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final float density = getResources().getDisplayMetrics().density;

    private float[] values = new float[0];
    private Integer limit;

    public TempChart(Context context, AttributeSet attrs) {
        super(context, attrs);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(2.5f * density);
        line.setStrokeJoin(Paint.Join.ROUND);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setColor(context.getColor(R.color.primary));
        limitLine.setStyle(Paint.Style.STROKE);
        limitLine.setStrokeWidth(1.5f * density);
        limitLine.setColor(context.getColor(R.color.bad));
        limitLine.setPathEffect(new DashPathEffect(new float[]{6 * density, 4 * density}, 0));
        grid.setColor(context.getColor(R.color.line));
        grid.setStrokeWidth(density);
        label.setColor(context.getColor(R.color.muted));
        label.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11,
                getResources().getDisplayMetrics()));
    }

    void show(Collection<Float> newValues, Integer newLimit) {
        values = new float[newValues.size()];
        int i = 0;
        for (float v : newValues) {
            values[i++] = v;
        }
        limit = newLimit;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (values.length < 2) {
            return;
        }
        float min = values[0];
        float max = values[0];
        for (float v : values) {
            min = Math.min(min, v);
            max = Math.max(max, v);
        }
        // Include the limit when it is near, so the reader sees how close it is.
        boolean showLimit = limit != null && limit > min - 8 && limit < max + 8;
        if (showLimit) {
            min = Math.min(min, limit);
            max = Math.max(max, limit);
        }
        min = (float) Math.floor(min - 0.5f);
        max = (float) Math.ceil(max + 0.5f);

        float left = label.measureText("-00°") + 6 * density;
        float top = label.getTextSize();
        float bottom = getHeight() - label.getTextSize() / 2;
        float right = getWidth() - 2 * density;

        drawGridLine(canvas, max, top, left, right);
        drawGridLine(canvas, min, bottom, left, right);
        if (showLimit) {
            float y = y(limit, min, max, top, bottom);
            path.rewind();
            path.moveTo(left, y);
            path.lineTo(right, y);
            canvas.drawPath(path, limitLine);
        }
        // The newest value is always at the right edge.
        float step = (right - left) / (BoardController.HISTORY - 1);
        path.rewind();
        for (int i = 0; i < values.length; i++) {
            float x = right - (values.length - 1 - i) * step;
            float y = y(values[i], min, max, top, bottom);
            if (i == 0) {
                path.moveTo(x, y);
            } else {
                path.lineTo(x, y);
            }
        }
        canvas.drawPath(path, line);
    }

    private void drawGridLine(Canvas canvas, float value, float y, float left, float right) {
        canvas.drawLine(left, y, right, y, grid);
        canvas.drawText(String.format(Locale.US, "%.0f°", value), 0,
                y + label.getTextSize() / 3, label);
    }

    private static float y(float v, float min, float max, float top, float bottom) {
        return bottom - (v - min) / (max - min) * (bottom - top);
    }
}
