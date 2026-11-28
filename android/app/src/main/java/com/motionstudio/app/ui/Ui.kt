package com.motionstudio.app.ui

import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Colors and small view factories shared by both screens. */
object Palette {
    val BG = Color.parseColor("#0A0C12")
    val BG_SOFT = Color.parseColor("#0E1119")
    val SURFACE = Color.parseColor("#151A24")
    val SURFACE_ALT = Color.parseColor("#11151E")
    val LINE = Color.parseColor("#242B3A")
    val TEXT = Color.parseColor("#E9EDF8")
    val MUTED = Color.parseColor("#8A93A9")
    val ACCENT = Color.parseColor("#6E8BFF")
    val ACCENT_2 = Color.parseColor("#A86BFF")
    val DANGER = Color.parseColor("#FF5D6C")
    val OK = Color.parseColor("#39D98A")
}

fun Context.dp(value: Float): Int = (value * resources.displayMetrics.density).toInt()

fun rounded(fillColor: Int, radius: Float = 18f, strokeColor: Int? = null, strokeWidth: Float = 1f): GradientDrawable {
    val drawable = GradientDrawable()
    drawable.shape = GradientDrawable.RECTANGLE
    drawable.cornerRadius = dipRadius(radius)
    drawable.setColor(fillColor)
    if (strokeColor != null) drawable.setStroke(strokeWidth.toInt().coerceAtLeast(1), strokeColor)
    return drawable
}

private fun dipRadius(radius: Float): Float = radius

fun accentDrawable(radius: Float = 16f): GradientDrawable {
    val drawable = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Palette.ACCENT, Palette.ACCENT_2))
    drawable.cornerRadius = radius
    return drawable
}

fun softGradient(radius: Float = 24f): GradientDrawable {
    val drawable = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        intArrayOf(Color.parseColor("#1B2545"), Color.parseColor("#141827"), Color.parseColor("#101320")),
    )
    drawable.cornerRadius = radius
    return drawable
}

fun Context.textView(
    text: String,
    size: Float = 14f,
    color: Int = Palette.TEXT,
    bold: Boolean = false,
    gravity: Int = Gravity.START,
): TextView = TextView(this).apply {
    this.text = text
    textSize = size
    setTextColor(color)
    if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
    this.gravity = gravity
    setLineSpacing(0f, 1.15f)
}

fun Context.chip(text: String, color: Int = Palette.ACCENT): TextView = TextView(this).apply {
    this.text = text
    textSize = 11f
    setTextColor(color)
    setPadding(dp(10f), dp(4f), dp(10f), dp(4f))
    background = rounded(
        Color.argb(28, Color.red(color), Color.green(color), Color.blue(color)),
        999f,
        Color.argb(70, Color.red(color), Color.green(color), Color.blue(color)),
    )
}

fun Context.actionButton(text: String, primary: Boolean = false, onClick: () -> Unit): TextView =
    TextView(this).apply {
        this.text = text
        textSize = 13f
        gravity = Gravity.CENTER
        setTextColor(if (primary) Color.WHITE else Palette.TEXT)
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(dp(16f), dp(11f), dp(16f), dp(11f))
        background = if (primary) accentDrawable(14f) else rounded(Palette.SURFACE, 14f, Palette.LINE)
        isClickable = true
        setOnClickListener { onClick() }
    }

fun Context.toast(message: String) {
    Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}

fun Context.askText(title: String, initial: String = "", hint: String = "", multiLine: Boolean = false, onOk: (String) -> Unit) {
    val input = EditText(this).apply {
        setText(initial)
        this.hint = hint
        setTextColor(Palette.TEXT)
        setHintTextColor(Palette.MUTED)
        setPadding(dp(14f), dp(10f), dp(14f), dp(10f))
        background = rounded(Palette.SURFACE_ALT, 12f, Palette.LINE)
        inputType = if (multiLine) {
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        } else {
            InputType.TYPE_CLASS_TEXT
        }
        if (multiLine) minLines = 5
    }
    val container = LinearLayout(this).apply {
        setPadding(dp(20f), dp(8f), dp(20f), dp(0f))
        addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
    AlertDialog.Builder(this)
        .setTitle(title)
        .setView(container)
        .setNegativeButton(android.R.string.cancel, null)
        .setPositiveButton(android.R.string.ok) { _, _ -> onOk(input.text.toString()) }
        .show()
}

fun Context.choose(title: String, items: List<String>, onPick: (Int) -> Unit) {
    AlertDialog.Builder(this)
        .setTitle(title)
        .setItems(items.toTypedArray()) { _, index -> onPick(index) }
        .setNegativeButton(android.R.string.cancel, null)
        .show()
}

val COLOR_SWATCHES = listOf(
    "#FFFFFF", "#E9EDF8", "#8A93A9", "#6E8BFF", "#A86BFF", "#4ED8FF",
    "#39D98A", "#FFD166", "#FF8A5C", "#FF5D6C", "#0A0C12", "#151A24",
)

fun Context.pickColor(initial: String?, title: String = "Цвет", onPick: (String) -> Unit) {
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(dp(20f), dp(12f), dp(20f), dp(12f))
    }
    val input = EditText(this).apply {
        setText(initial ?: "#FFFFFF")
        setTextColor(Palette.TEXT)
        background = rounded(Palette.SURFACE_ALT, 12f, Palette.LINE)
        setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
    }
    val swatches = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
    }
    COLOR_SWATCHES.forEach { hex ->
        swatches.addView(View(this).apply {
            background = rounded(Color.parseColor(hex), 999f, Palette.LINE)
            setOnClickListener { input.setText(hex) }
        }, LinearLayout.LayoutParams(dp(26f), dp(26f)).apply { marginEnd = dp(8f) })
    }
    val scroll = android.widget.HorizontalScrollView(this).apply { addView(swatches) }
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20f), dp(10f), dp(20f), dp(0f))
        addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12f) })
    }
    AlertDialog.Builder(this)
        .setTitle(title)
        .setView(column)
        .setNegativeButton(android.R.string.cancel, null)
        .setPositiveButton(android.R.string.ok) { _, _ -> onPick(input.text.toString().trim()) }
        .show()
}

/** One tile of a [pickSheet]: title, optional caption and a small preview image. */
class SheetItem(
    val title: String,
    val subtitle: String = "",
    val preview: Bitmap? = null,
    val glyph: String = "",
)

/**
 * Bottom sheet with picture tiles instead of a plain list of strings: every entry
 * shows what it creates, which is how layers, 3D objects and media are added.
 */
fun Context.pickSheet(
    title: String,
    subtitle: String? = null,
    items: List<SheetItem>,
    onPick: (Int) -> Unit,
) {
    val dialog = Dialog(this)
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(Palette.SURFACE, dp(22f).toFloat(), Palette.LINE)
        setPadding(dp(16f), dp(16f), dp(16f), dp(8f))
    }
    column.addView(textView(title, 17f, Palette.TEXT, bold = true))
    if (!subtitle.isNullOrBlank()) {
        column.addView(textView(subtitle, 11f, Palette.MUTED).apply { setPadding(0, dp(5f), 0, 0) })
    }

    val grid = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(12f), 0, 0)
    }
    items.chunked(3).forEachIndexed { rowIndex, row ->
        val rowView = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.forEachIndexed { col, item ->
            val position = rowIndex * 3 + col
            rowView.addView(
                sheetCell(item) {
                    dialog.dismiss()
                    onPick(position)
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = if (col < 2) dp(8f) else 0
                },
            )
        }
        repeat(3 - row.size) {
            rowView.addView(View(this), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        grid.addView(rowView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(8f)
        })
    }

    val scroll = ScrollView(this).apply { addView(grid) }
    column.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    column.addView(
        textView("Закрыть", 13f, Palette.MUTED, gravity = Gravity.CENTER).apply {
            setPadding(0, dp(10f), 0, dp(8f))
            setOnClickListener { dialog.dismiss() }
        },
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
    )

    dialog.setContentView(column)
    dialog.window?.apply {
        setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        setLayout(
            (resources.displayMetrics.widthPixels * 0.94f).toInt(),
            (resources.displayMetrics.heightPixels * 0.78f).toInt(),
        )
        setGravity(Gravity.BOTTOM)
        setDimAmount(0.55f)
    }
    dialog.show()
}

private fun Context.sheetCell(item: SheetItem, onClick: () -> Unit): View {
    val cell = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(Palette.SURFACE_ALT, dp(14f).toFloat(), Palette.LINE)
        setPadding(dp(8f), dp(8f), dp(8f), dp(9f))
        isClickable = true
        setOnClickListener { onClick() }
    }
    val frame = FrameLayout(this).apply {
        background = rounded(Color.parseColor("#07090E"), dp(10f).toFloat())
    }
    if (item.preview != null) {
        frame.addView(ImageView(this).apply {
            setImageBitmap(item.preview)
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    } else {
        frame.addView(
            textView(item.glyph.ifBlank { "◆" }, 24f, Palette.ACCENT, gravity = Gravity.CENTER),
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
    }
    cell.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(58f)))
    cell.addView(textView(item.title, 12f, Palette.TEXT, bold = true).apply { setPadding(0, dp(7f), 0, 0) })
    if (item.subtitle.isNotBlank()) cell.addView(textView(item.subtitle, 9.5f, Palette.MUTED))
    return cell
}

fun Context.progressDialog(title: String): AlertDialog {
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(22f), dp(10f), dp(22f), dp(6f))
        addView(textView(title, 14f, Palette.MUTED))
        addView(android.widget.ProgressBar(this@progressDialog, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            id = android.R.id.progress
            progressTintList = android.content.res.ColorStateList.valueOf(Palette.ACCENT)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(8f)).apply { topMargin = dp(14f) })
    }
    return AlertDialog.Builder(this)
        .setTitle("Экспорт")
        .setView(column)
        .setCancelable(false)
        .create()
}
