package im.angry.openeuicc.keeper

import android.graphics.Paint
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.google.android.material.tabs.TabLayout

/** Relative to the text size. Together with a weight of 500, it looks like one of about 650. */
private const val STROKE = 0.02f

/**
 * Makes the strokes thicker. Some systems, like ColorOS, show weights above 500 as normal ones,
 * so this can't be left to the font.
 */
fun TextView.embolden() {
    paint.style = Paint.Style.FILL_AND_STROKE
    paint.strokeJoin = Paint.Join.ROUND
    paint.strokeWidth = textSize * STROKE
    invalidate()
}

/** Tabs are added again on every refresh. */
fun TabLayout.emboldenTabs() {
    fun apply(tab: View) {
        if (tab is ViewGroup) for (i in 0 until tab.childCount) (tab.getChildAt(i) as? TextView)?.embolden()
    }

    val strip = getChildAt(0) as ViewGroup
    for (i in 0 until strip.childCount) apply(strip.getChildAt(i))
    strip.setOnHierarchyChangeListener(object : ViewGroup.OnHierarchyChangeListener {
        override fun onChildViewAdded(parent: View, child: View) = apply(child)
        override fun onChildViewRemoved(parent: View, child: View) = Unit
    })
}
