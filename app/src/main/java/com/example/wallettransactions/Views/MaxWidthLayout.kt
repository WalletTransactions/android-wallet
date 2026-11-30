package com.example.wallettransactions.Views

import android.content.Context
import android.util.AttributeSet
import android.widget.FrameLayout
import com.example.wallettransactions.R

/**
 * Колонка ограниченной ширины по центру (openspec tablet-layout, D3). В XML —
 * `app:contentMaxWidth` (не `maxWidth`: такое имя уже занято constraintlayout).
 *
 * Сам контейнер занимает всю ширину, которую ему дали, а содержимое меряется не шире
 * [maxWidth] и ставится по центру; поля по бокам — фон родителя. `maxWidth = 0` —
 * без ограничения: на телефоне контейнер ведёт себя как обычный FrameLayout.
 * Значение задаётся ресурсом `@dimen/content_max_width` (0 / 640dp в values-sw480dp).
 */
class MaxWidthLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    var maxWidth: Int = 0
        set(value) {
            if (field != value) {
                field = value
                requestLayout()
            }
        }

    init {
        if (attrs != null) {
            val a = context.obtainStyledAttributes(attrs, R.styleable.MaxWidthLayout, defStyleAttr, 0)
            maxWidth = a.getDimensionPixelSize(R.styleable.MaxWidthLayout_contentMaxWidth, 0)
            a.recycle()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val mode = MeasureSpec.getMode(widthMeasureSpec)
        val size = MeasureSpec.getSize(widthMeasureSpec)
        if (maxWidth <= 0 || mode == MeasureSpec.UNSPECIFIED || size <= maxWidth) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            return
        }
        // Содержимое — как будто экран шириной maxWidth; сам контейнер — на всю ширину.
        super.onMeasure(MeasureSpec.makeMeasureSpec(maxWidth, mode), heightMeasureSpec)
        val width = if (mode == MeasureSpec.EXACTLY) size else maxOf(measuredWidth, size)
        setMeasuredDimension(width, measuredHeight)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val width = right - left
        if (maxWidth <= 0 || width <= maxWidth) {
            super.onLayout(changed, left, top, right, bottom)
            return
        }
        val inset = (width - maxWidth) / 2
        // FrameLayout раскладывает детей в полосе [0, maxWidth], затем сдвигаем её в центр.
        super.onLayout(changed, left, top, left + maxWidth, bottom)
        for (i in 0 until childCount) getChildAt(i).offsetLeftAndRight(inset)
    }
}
