package com.alhawary.payroll

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class Worker(
    val id: String, val name: String, val category: String, val daily: Int,
    val phone: String, val nationalId: String
)

data class DayRecord(
    val workerId: String, val date: String, val status: String,
    val overtime: Int, val deduction: Int, val bonus: Int, val advance: Int
)

class MainActivity : Activity() {
    private val workers = mutableListOf<Worker>()
    private val records = mutableListOf<DayRecord>()
    private lateinit var root: LinearLayout
    private lateinit var content: LinearLayout
    private val prefs by lazy { getSharedPreferences("alhawary_data", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        loadData()
        buildShell()
        showWorkers()
    }

    private fun buildShell() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 18, 18, 18)
            setBackgroundColor(0xFFF4F6F8.toInt())
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(12, 22, 12, 22)
            setBackgroundColor(0xFF17243A.toInt())
        }
        header.addView(label("الهواري", 30, 0xFFFFC857.toInt(), true))
        header.addView(label("لإدارة العمال والمرتبات", 18, 0xFFFFFFFF.toInt(), true))
        root.addView(header, LinearLayout.LayoutParams(-1, -2))
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        nav.addView(navButton("العمال") { showWorkers() }, weight())
        nav.addView(navButton("الحضور") { showAttendance() }, weight())
        nav.addView(navButton("المرتبات") { showPayroll() }, weight())
        root.addView(nav)
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(4, 14, 4, 4)
        }
        val scroll = ScrollView(this)
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    private fun weight() = LinearLayout.LayoutParams(0, 52, 1f)
    private fun label(text: String, size: Int = 16, color: Int = 0xFF17243A.toInt(), bold: Boolean = false) =
        TextView(this).apply {
            this.text = text; textSize = size.toFloat(); setTextColor(color)
            gravity = Gravity.CENTER; if (bold) setTypeface(null, Typeface.BOLD)
            setPadding(8, 8, 8, 8)
        }
    private fun navButton(text: String, action: () -> Unit) = Button(this).apply {
        this.text = text; textSize = 13f; setOnClickListener { action() }
    }
    private fun actionButton(text: String, action: () -> Unit) = Button(this).apply {
        this.text = text; setOnClickListener { action() }
    }
    private fun field(hint: String, type: Int = 1) = EditText(this).apply {
        this.hint = hint; textSize = 16f; inputType = type; setSingleLine(true)
        gravity = Gravity.RIGHT
    }
    private fun clear(title: String) {
        content.removeAllViews()
        content.addView(label(title, 22, 0xFF17243A.toInt(), true))
    }
    private fun showWorkers() {
        clear("بيانات العمال")
        content.addView(actionButton("＋ إضافة عامل") { addWorkerDialog() })
        val search = field("ابحث بالاسم أو رقم الهاتف")
        content.addView(search)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(list)
        fun refresh(q: String = "") {
            list.removeAllViews()
            workers.filter { it.name.contains(q, true) || it.phone.contains(q) }.forEach { w ->
                val box = card()
                box.addView(label(w.name, 18, 0xFF17243A.toInt(), true))
                box.addView(label("${w.category}  •  ${w.daily} جنيه/يوم"))
                box.addView(label("الهاتف: ${w.phone}"))
                box.addView(label("الرقم القومي: ${w.nationalId}"))
                box.addView(actionButton("تسجيل حضور / تفاصيل") { attendanceDialog(w) })
                list.addView(box)
            }
        }
        search.addTextChangedListener(SimpleWatcher { refresh(it) })
        refresh()
    }
    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(10, 8, 10, 8)
        setBackgroundColor(0xFFFFFFFF.toInt())
        val p = LinearLayout.LayoutParams(-1, -2); p.setMargins(0, 8, 0, 8); layoutParams = p
    }
    private fun addWorkerDialog() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(20, 4, 20, 4) }
        val name = field("اسم العامل")
        val cat = Spinner(this)
        cat.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, listOf("مساعد", "فني", "أخرى"))
        val daily = field("الأجر اليومي بالجنيه", 2)
        val phone = field("رقم الهاتف", 3)
        val nid = field("الرقم القومي", 3)
        listOf(name, cat, daily, phone, nid).forEach { box.addView(it) }
        AlertDialog.Builder(this).setTitle("إضافة عامل").setView(box)
            .setPositiveButton("حفظ") { _, _ ->
                val n = name.text.toString().trim()
                val d = daily.text.toString().toIntOrNull() ?: 0
                if (n.isNotEmpty() && d > 0) {
                    workers.add(Worker(System.currentTimeMillis().toString(), n, cat.selectedItem.toString(), d,
                        phone.text.toString(), nid.text.toString()))
                    saveData(); showWorkers()
                } else toast("أدخل الاسم والأجر اليومي بشكل صحيح")
            }.setNegativeButton("إلغاء", null).show()
    }
    private fun showAttendance() {
        clear("تسجيل الحضور اليومي")
        content.addView(label("اختر العامل ثم سجّل حالة اليوم وساعات السهر."))
        workers.forEach { w ->
            val b = card()
            b.addView(label("${w.name} — ${w.category} (${w.daily} جنيه)"))
            b.addView(actionButton("تسجيل اليوم") { attendanceDialog(w) })
            content.addView(b)
        }
        if (workers.isEmpty()) content.addView(label("أضف العمال أولاً من صفحة العمال."))
    }
    private fun attendanceDialog(w: Worker) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(18, 4, 18, 4) }
        val status = Spinner(this)
        status.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item,
            listOf("يوم كامل", "غياب", "نصف يوم", "نصف يوم زيادة"))
        val hours = field("ساعات السهر (0 إلى 12)", 2)
        val deduction = field("خصم يدوي بالجنيه", 2)
        val bonus = field("إضافة بالجنيه", 2)
        val advance = field("سلفة اليوم بالجنيه", 2)
        box.addView(status); box.addView(hours); box.addView(deduction); box.addView(bonus); box.addView(advance)
        AlertDialog.Builder(this).setTitle("حضور ${w.name}").setView(box)
            .setPositiveButton("حفظ") { _, _ ->
                val h = (hours.text.toString().toIntOrNull() ?: 0).coerceIn(0, 12)
                val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                records.add(DayRecord(w.id, date, status.selectedItem.toString(), h,
                    deduction.text.toString().toIntOrNull() ?: 0,
                    bonus.text.toString().toIntOrNull() ?: 0,
                    advance.text.toString().toIntOrNull() ?: 0))
                saveData(); toast("تم حفظ سجل اليوم"); showAttendance()
            }.setNegativeButton("إلغاء", null).show()
    }
    private fun showPayroll() {
        clear("ملخص المرتبات")
        content.addView(label("الحسابات المسجلة — راجع البيانات قبل اعتماد الصرف."))
        var total = 0
        workers.forEach { w ->
            val rs = records.filter { it.workerId == w.id }
            var days = 0.0; var overtime = 0; var deductions = 0; var bonuses = 0; var advances = 0
            rs.forEach { r ->
                days += when (r.status) {
                    "يوم كامل" -> 1.0
                    "نصف يوم" -> 0.5
                    "نصف يوم زيادة" -> 1.5
                    else -> 0.0
                }
                overtime += r.overtime
                deductions += r.deduction
                bonuses += r.bonus
                advances += r.advance
            }
            val hourly = if (w.category == "فني") 100 else 75
            val base = (days * w.daily).toInt()
            val otPay = overtime * hourly
            val net = base + otPay + bonuses - deductions - advances
            total += net
            val b = card()
            b.addView(label(w.name, 18, 0xFF17243A.toInt(), true))
            b.addView(label("الأيام: $days  |  الأساسي: $base جنيه"))
            b.addView(label("السهر: $overtime ساعة × $hourly = $otPay جنيه"))
            b.addView(label("الإضافات: $bonuses  |  الخصومات: $deductions  |  السلف: $advances"))
            b.addView(label("الصافي: $net جنيه", 18, 0xFF16734A.toInt(), true))
            content.addView(b)
        }
        content.addView(label("إجمالي المستحقات: $total جنيه", 20, 0xFF17243A.toInt(), true))
        content.addView(label("ملاحظة: هذه نسخة تأسيسية؛ سجل الأسبوع والتقارير التفصيلية وترحيل باقي السلفة ستضاف في التحديثات التالية."))
    }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun saveData() {
        val wa = JSONArray()
        workers.forEach { wa.put(JSONObject().put("id", it.id).put("name", it.name).put("category", it.category)
            .put("daily", it.daily).put("phone", it.phone).put("nationalId", it.nationalId)) }
        val ra = JSONArray()
        records.forEach { ra.put(JSONObject().put("workerId", it.workerId).put("date", it.date).put("status", it.status)
            .put("overtime", it.overtime).put("deduction", it.deduction).put("bonus", it.bonus).put("advance", it.advance)) }
        prefs.edit().putString("workers", wa.toString()).putString("records", ra.toString()).apply()
    }
    private fun loadData() {
        try {
            val wa = JSONArray(prefs.getString("workers", "[]"))
            for (i in 0 until wa.length()) {
                val o = wa.getJSONObject(i)
                workers.add(Worker(o.getString("id"), o.getString("name"), o.getString("category"),
                    o.getInt("daily"), o.optString("phone"), o.optString("nationalId")))
            }
            val ra = JSONArray(prefs.getString("records", "[]"))
            for (i in 0 until ra.length()) {
                val o = ra.getJSONObject(i)
                records.add(DayRecord(o.getString("workerId"), o.getString("date"), o.getString("status"),
                    o.optInt("overtime"), o.optInt("deduction"), o.optInt("bonus"), o.optInt("advance")))
            }
        } catch (_: Exception) { }
    }
}

class SimpleWatcher(val changed: (String) -> Unit) : android.text.TextWatcher {
    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { changed(s?.toString() ?: "") }
    override fun afterTextChanged(s: android.text.Editable?) {}
}
