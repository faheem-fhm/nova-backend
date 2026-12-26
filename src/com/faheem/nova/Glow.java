package com.faheem.nova;
import android.content.Context;
import android.graphics.*;
import android.view.View;

public class Glow extends View {
  float level = 0.15f, shown = 0.15f;
  final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
  final int[] c = {0xFF00E5FF, 0xFF3A6BFF, 0xFFB84DFF, 0xFFFF4D8D, 0xFFFFB347, 0xFF00E5FF};
  public Glow(Context x) { super(x); }
  protected void onDraw(Canvas v) {
    int w = getWidth(), h = getHeight();
    float d = getResources().getDisplayMetrics().density, t = (System.currentTimeMillis() % 100000) / 1000f;
    shown += (level - shown) * 0.22f;
    Matrix m = new Matrix(); m.setRotate(t * 105, w / 2f, h / 2f);
    SweepGradient g = new SweepGradient(w / 2f, h / 2f, c, null); g.setLocalMatrix(m);
    p.setShader(g); p.setStyle(Paint.Style.STROKE);
    for (int i = 7; i > 0; i--) {
      p.setStrokeWidth(i * d * (3.2f + 7.5f * shown));
      p.setAlpha(18 + (7 - i) * 18);
      v.drawRoundRect(new RectF(2 * d, 2 * d, w - 2 * d, h - 2 * d), 38 * d, 38 * d, p);
    }
    float cx = w / 2f, cy = h - 72 * d, r = 34 * d * (1 + 0.42f * shown);
    p.setStyle(Paint.Style.FILL);
    for (int i = 0; i < 4; i++) {
      double a = t * (1.9 + i * 0.45) + i * 1.57;
      float x = cx + (float) Math.cos(a) * r * 0.28f, y = cy + (float) Math.sin(a) * r * 0.28f;
      p.setShader(new RadialGradient(x, y, r, new int[]{c[i], c[i] & 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
      p.setAlpha(240); v.drawCircle(x, y, r, p);
    }
    p.setShader(new RadialGradient(cx, cy, r * 0.55f, new int[]{0xF0FFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
    p.setAlpha(210); v.drawCircle(cx, cy, r * 0.55f, p);
    postInvalidateOnAnimation();
  }
}
