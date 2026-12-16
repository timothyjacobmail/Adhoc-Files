package com.adhocsafety.sitereport;

import android.graphics.RectF;

final class PreviewField {
    final int page;
    final String id;
    final RectF bounds;

    PreviewField(int page, String id, float left, float top, float right, float bottom) {
        this.page = page;
        this.id = id;
        this.bounds = new RectF(left, top, right, bottom);
    }
}
