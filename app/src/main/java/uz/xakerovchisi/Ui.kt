package uz.xakerovchisi

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.LinearLayout

/**
 * Yagona dizayn: alohida kartalarda yaratilgan oddiy Button va EditText'larni
 * ilovaning umumiy (qorong'u, yumaloq) uslubiga keltiradi. Har bir view faqat bir marta o'zgartiriladi.
 */
object Ui {
    private const val TAG = "ui"

    fun restyle(root: View) {
        val d = root.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()

        if (root is Button && root !is CompoundButton) {
            if (root.tag != TAG) {
                root.tag = TAG
                root.isAllCaps = false
                root.textSize = 13f
                root.setTextColor(Color.parseColor("#E6EDF3"))
                val g = GradientDrawable()
                g.setColor(Color.parseColor("#21262D"))
                g.cornerRadius = dp(12).toFloat()
                g.setStroke(dp(1), Color.parseColor("#3D444D"))
                root.background = g
                root.stateListAnimator = null
                root.minHeight = dp(44)
                root.minimumHeight = dp(44)
                root.setPadding(dp(14), dp(8), dp(14), dp(8))
                val lp = root.layoutParams
                if (lp is LinearLayout.LayoutParams && lp.topMargin == 0 && lp.bottomMargin == 0) {
                    lp.setMargins(0, dp(6), 0, 0)
                    root.layoutParams = lp
                }
            }
        } else if (root is EditText) {
            if (root.tag != TAG) {
                root.tag = TAG
                val g = GradientDrawable()
                g.setColor(Color.parseColor("#0D1117"))
                g.cornerRadius = dp(10).toFloat()
                g.setStroke(dp(1), Color.parseColor("#30363D"))
                root.background = g
                root.setPadding(dp(12), dp(10), dp(12), dp(10))
                root.setTextColor(Color.parseColor("#E6EDF3"))
                root.setHintTextColor(Color.parseColor("#6E7681"))
            }
        }
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) restyle(root.getChildAt(i))
        }
    }
}
