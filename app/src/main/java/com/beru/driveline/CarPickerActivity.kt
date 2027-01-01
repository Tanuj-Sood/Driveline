package com.beru.driveline

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView

/** Searchable per-model car picker, grouped by brand, with live preview.
 *  Selecting a model persists immediately. */
class CarPickerActivity : Activity() {
    private lateinit var preview: CarHeroView
    private lateinit var previewLabel: TextView
    private lateinit var previewBadge: BrandBadgeView
    private lateinit var adapter: ModelAdapter
    private var rows: List<Any> = emptyList() // String = brand header, CarModel = row

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try { Theme.apply(this) } catch (_: Throwable) { }
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Theme.SURFACE)
            setPadding(dp(24), dp(16), dp(24), dp(16))
        }
        root.addView(TextView(this).apply {
            text = "Choose your car"
            textSize = 28f; setTextColor(Theme.TEXT_PRIMARY)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        preview = CarHeroView(this).apply {
            accent = Prefs.accent(this@CarPickerActivity)
            paintColor = Prefs.paint(this@CarPickerActivity)
            model = CarLibrary.byId(Prefs.carModelId(this@CarPickerActivity))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(180))
        }
        root.addView(preview)
        val labelRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        previewBadge = BrandBadgeView(this).apply {
            brand = preview.model.brand
            accent = Prefs.accent(this@CarPickerActivity)
            layoutParams = LinearLayout.LayoutParams(dp(170), dp(96))
        }
        labelRow.addView(previewBadge)
        previewLabel = TextView(this).apply {
            text = preview.model.label
            textSize = 20f; setTextColor(Theme.TEXT_PRIMARY); gravity = Gravity.CENTER
            setPadding(dp(12), 0, 0, 0)
        }
        labelRow.addView(previewLabel)
        root.addView(labelRow)

        val search = EditText(this).apply {
            hint = "Search brand or model"
            textSize = 20f; setTextColor(Theme.TEXT_PRIMARY)
            setHintTextColor(Theme.TEXT_SECONDARY)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(64))
        }
        root.addView(search)

        val list = ListView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            dividerHeight = 1
        }
        adapter = ModelAdapter()
        list.adapter = adapter
        list.setOnItemClickListener { _, _, pos, _ ->
            (rows.getOrNull(pos) as? CarModel)?.let { model ->
                Prefs.saveCarModel(this, model.id)
                Prefs.saveCarPhoto(this, null)
                preview.model = model
                previewLabel.text = model.label
                previewBadge.brand = model.brand
                adapter.notifyDataSetChanged()
            }
        }
        root.addView(list)
        setContentView(root)

        rebuild("")
        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) = rebuild(s?.toString() ?: "")
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
    }

    private fun rebuild(query: String) {
        val q = query.trim().lowercase()
        val filtered = CarLibrary.MODELS.filter {
            q.isEmpty() || it.label.lowercase().contains(q) ||
                it.aliases.contains(q)
        }.sortedWith(compareBy({ it.brand }, { it.model }, { it.year }))
        val out = mutableListOf<Any>()
        var lastBrand: String? = null
        for (model in filtered) {
            if (model.brand != lastBrand) { out.add(model.brand); lastBrand = model.brand }
            out.add(model)
        }
        rows = out
        adapter.notifyDataSetChanged()
    }

    private inner class ModelAdapter : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(pos: Int) = rows[pos]
        override fun getItemId(pos: Int) = pos.toLong()
        override fun isEnabled(pos: Int) = rows[pos] is CarModel
        override fun getView(pos: Int, convert: View?, parent: ViewGroup): View {
            val density = resources.displayMetrics.density
            val row = rows[pos]
            return if (row is String) {
                TextView(this@CarPickerActivity).apply {
                    text = row.uppercase()
                    textSize = 14f; setTextColor(Theme.TEXT_SECONDARY)
                    setPadding((8 * density).toInt(), (20 * density).toInt(),
                        (8 * density).toInt(), (8 * density).toInt())
                }
            } else {
                val model = row as CarModel
                val selected = model.id == Prefs.carModelId(this@CarPickerActivity)
                TextView(this@CarPickerActivity).apply {
                    text = (if (selected) "✓  " else "    ") + model.label
                    textSize = 20f
                    setTextColor(if (selected) Prefs.accent(this@CarPickerActivity)
                        else Theme.TEXT_PRIMARY)
                    gravity = Gravity.CENTER_VERTICAL
                    minHeight = (64 * density).toInt()
                    setPadding((8 * density).toInt(), 0, (8 * density).toInt(), 0)
                }
            }
        }
    }
}
