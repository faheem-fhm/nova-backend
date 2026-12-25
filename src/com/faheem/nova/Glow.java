package com.faheem.nova;
import android.content.Context;
import android.graphics.*;
import android.view.View;

public class Glow extends View {
  float level = 0.15f, shown = 0.15f;
  final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
  final int[] c = {0xFF00C9A7, 0xFF3A6BFF, 0xFFFFB347, 0xFFFF5E78, 0xFF00C9A7};
  public Glow(Context x) { super(x); }
  protected void onDraw(Canvas v) {
    int w = getWidth(), h = getHeight();
    float d = getResources().getDisplayMetrics().density, t = (System.currentTimeMillis() % 100000) / 1000f;
    shown += (level - shown) * 0.2f;
    Matrix m = new Matrix(); m.setRotate(t * 70, w / 2f, h / 2f);
    SweepGradient g = new SweepGradient(w / 2f, h / 2f, c, null); g.setLocalMatrix(m);
    p.setShader(g); p.setStyle(Paint.Style.STROKE);
    for (int i = 6; i > 0; i--) {
      p.setStrokeWidth(i * d * (3 + 7 * shown)); p.setAlpha(28 + (6 - i) * 14);
      v.drawRoundRect(new RectF(0, 0, w, h), 34 * d, 34 * d, p);
    }
    float cx = w / 2f, cy = h - 80 * d, r = 34 * d * (1 + 0.35f * shown);
    p.setStyle(Paint.Style.FILL);
    for (int i = 0; i < 4; i++) {
      double a = t * (1.4 + i * 0.35) + i * 1.57;
      float x = cx + (float) Math.cos(a) * r * 0.3f, y = cy + (float) Math.sin(a) * r * 0.3f;
      p.setShader(new RadialGradient(x, y, r, new int[]{c[i], c[i] & 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
      p.setAlpha(230); v.drawCircle(x, y, r, p);
    }
    postInvalidateOnAnimation();
  }
}
