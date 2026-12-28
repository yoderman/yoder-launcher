package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.provider.ContactsContract
import android.text.TextPaint
import android.text.TextUtils
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import java.util.Date
import kotlin.concurrent.thread
import kotlin.math.roundToInt

const val PHONE_REQUEST = 4

/** One row of a phone list; a row without [pick] is a message. */
class PhoneRow(
    val text: String,
    val icon: Int = 0,
    val aside: String = "",
    val centred: Boolean = false,
    val pick: (() -> Unit)? = null,
)

/**
 * The Phone page, after the reference's top screen: History, Favorites, Contacts and Keypad down the
 * left, and Select Device, which opens the registered devices. Calls are placed through the unit's
 * Bluetooth service, whose own window then shows them.
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
class PhoneView(
    context: Context,
    onTitle: () -> Unit,
    private val selectDevice: () -> Unit,
    private val message: (String) -> Unit,
) : LinearLayout(context) {
    private val metrics = ScreenMetrics(context)
    private val u = metrics.u
    private val bar = TitleBar(context, R.string.menu_phone, onTitle)
    private val split: SplitView
    private val bluetooth = Bluetooth(context)

    private var tab = HISTORY
    private var person: Contact? = null // Whose details are showing.
    private var wanted: String? = null // Whose to show once the contacts are read.
    private var contacts = emptyList<Contact>()
    private var calls = emptyList<Call>()
    private var typed = ""
    private var number: AppText? = null
    private var loading = 0
    private var listAt = 0

    init {
        orientation = VERTICAL
        background = palette.panel()
        isClickable = true // Touches must not fall through to the map.
        addView(bar, LayoutParams(MATCH_PARENT, metrics.barHeight))
        split = SplitView(
            context,
            listOf(
                Category(R.string.phone_history, R.drawable.ic_clock),
                Category(R.string.phone_favorites, R.drawable.ic_star),
                Category(R.string.phone_contacts, R.drawable.ic_person),
                Category(R.string.phone_keypad, R.drawable.ic_keypad),
                Category(R.string.phone_select_device, R.drawable.ic_phone),
            ),
            ::choose,
            ::back,
        )
        addView(split, LayoutParams(MATCH_PARENT, 0, 1f))
    }

    /** Shows the page afresh. */
    fun open() {
        PhoneLink.bind(context)
        person = null
        typed = ""
        listAt = 0
        split.reset()
        title()
        val missing = PhoneData.permissions.filterNot { PhoneData.allowed(context, it) }
        if (missing.isNotEmpty()) (context as Activity).requestPermissions(missing.toTypedArray(), PHONE_REQUEST)
        watch()
        load()
    }

    /** Opens for Home's widget: at one of the favourites, at the contacts, or at the history. */
    fun openAt(name: String?, atContacts: Boolean) {
        tab = when {
            name != null -> FAVORITES
            atContacts -> CONTACTS
            else -> HISTORY
        }
        wanted = name
        open()
        split.select(tab)
        show()
    }

    /** Back from a contact's details; false when already at a list. */
    fun stepBack(): Boolean {
        if (person == null) return false
        back()
        return true
    }

    private fun back() {
        person = null
        show(listAt)
    }

    /** After the permission question is answered. */
    fun onPermissionAnswer() {
        watch()
        load()
    }

    private fun choose(index: Int) {
        if (index == DEVICES) {
            split.select(tab)
            selectDevice()
            return
        }
        tab = index
        person = null
        show()
    }

    private fun connected() = bluetooth.phones().firstOrNull { bluetooth.connected(it, Link.PHONE) }

    private fun title() {
        val phone = connected()
        if (phone == null) bar.setTitle(R.string.menu_phone) else bar.setTitle(bluetooth.nameOf(phone))
    }

    /** Reads the lists away from the screen's thread: a phonebook can run to thousands. */
    private fun load() {
        val mine = ++loading
        val app = context.applicationContext
        thread {
            val people = PhoneData.contacts(app)
            val history = PhoneData.history(app, people)
            post {
                if (mine != loading) return@post
                contacts = people
                calls = history
                val name = wanted ?: person?.name
                person = people.firstOrNull { it.name == name }
                wanted = null
                if (tab != KEYPAD) show(split.scrolledTo)
            }
        }
    }

    private fun show(at: Int = 0) {
        number = null
        val who = person
        if (who != null) return split.show(details(who), 0, rows = true, canGoBack = true)
        if (tab == KEYPAD) return split.show(keypad(), 0, canGoBack = false)
        val rows = when (tab) {
            HISTORY -> history()
            FAVORITES -> favorites()
            else -> people()
        }
        split.show(PhoneList(context, rows), at, rows = true, canGoBack = false)
    }

    private fun history(): List<PhoneRow> {
        val pattern = if (General.hour24(context)) "MMM d H:mm" else "MMM d h:mm a"
        val rows = calls.map { call ->
            val icon = when (call.kind) {
                CallLog.Calls.OUTGOING_TYPE -> R.drawable.ic_call_out
                CallLog.Calls.MISSED_TYPE, CallLog.Calls.REJECTED_TYPE -> R.drawable.ic_call_missed
                else -> R.drawable.ic_call_in
            }
            val who = call.name ?: call.number.ifEmpty { context.getString(R.string.phone_unknown) }
            val label = if (call.count > 1) "$who (${call.count})" else who
            PhoneRow(label, icon, DateFormat.format(pattern, Date(call.time)).toString()) { dial(call.number) }
        }
        val empty = listOf(PhoneRow(context.getString(R.string.phone_no_history), centred = true))
        return rows.ifEmpty { empty } + update(PhoneLink.HISTORY)
    }

    private fun favorites(): List<PhoneRow> = PhoneData.favorites(context)
        .map { (name, number) -> PhoneRow(name, R.drawable.ic_star, number) { dial(number) } }
        .ifEmpty { listOf(PhoneRow(context.getString(R.string.phone_no_favorites), centred = true)) }

    private fun people(): List<PhoneRow> {
        val rows = contacts.map { contact ->
            PhoneRow(contact.name, R.drawable.ic_person) {
                listAt = split.scrolledTo
                person = contact
                show()
            }
        }
        val empty = listOf(PhoneRow(context.getString(R.string.phone_no_contacts), centred = true))
        return rows.ifEmpty { empty } + update(PhoneLink.CONTACTS)
    }

    /** The last row of a list that can be fetched again. */
    private fun update(type: Int) = if (PhoneData.permissions.any { !PhoneData.allowed(context, it) }) {
        PhoneRow(context.getString(R.string.phone_allow), centred = true) {
            context.startActivity(appSettings(context))
        }
    } else {
        PhoneRow(context.getString(R.string.phone_update), centred = true) {
            message(context.getString(if (PhoneLink.download(type)) R.string.phone_updating else R.string.phone_no_phone))
        }
    }

    private fun details(contact: Contact): View {
        val favorite = PhoneData.isFavorite(context, contact)
        val rows = listOf(PhoneRow(contact.name, if (favorite) R.drawable.ic_star else R.drawable.ic_person)) +
            contact.numbers.map { PhoneRow("${it.type}  ${it.number}", R.drawable.ic_phone) { dial(it.number) } } +
            PhoneRow(context.getString(if (favorite) R.string.phone_remove_favorite else R.string.phone_add_favorite), centred = true) {
                PhoneData.setFavorite(context, contact, !favorite)
                show(split.scrolledTo)
            }
        return PhoneList(context, rows)
    }

    private fun keypad(): View = LinearLayout(context).apply {
        orientation = VERTICAL
        setPadding(px(2.7f), metrics.headroom, px(2.7f), px(2f))
        val entry = AppText(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_PX, u * 6f)
            setTextColor(palette.ink)
            gravity = Gravity.CENTER_VERTICAL
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.START
            setPadding(px(2.7f), 0, px(2.7f), 0)
            background = face(palette.field)
            text = typed
        }
        number = entry
        val top = LinearLayout(context)
        top.addView(entry, LayoutParams(0, MATCH_PARENT, 1f))
        top.addView(key("←") { type(typed.dropLast(1)) }.apply {
            setOnLongClickListener {
                type("")
                true
            }
        }, LayoutParams(px(13f), MATCH_PARENT).apply { marginStart = px(1f) })
        top.addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_phone)
            setColorFilter(palette.ink)
            background = face(palette.primary)
            setPadding(0, px(2f), 0, px(2f))
            setOnClickListener { if (typed.isNotEmpty()) dial(typed) }
        }, LayoutParams(px(22f), MATCH_PARENT).apply { marginStart = px(1f) })
        addView(top, LayoutParams(MATCH_PARENT, px(11f)))
        for (line in listOf("123", "456", "789", "*0#")) {
            val row = LinearLayout(context)
            for ((index, digit) in line.withIndex()) {
                val button = key(digit.toString()) { type(typed + digit) }
                if (digit == '0') button.setOnLongClickListener {
                    type("$typed+")
                    true
                }
                row.addView(button, LayoutParams(0, MATCH_PARENT, 1f).apply { marginStart = if (index == 0) 0 else px(1f) })
            }
            addView(row, LayoutParams(MATCH_PARENT, 0, 1f).apply { topMargin = px(1f) })
        }
    }

    private fun type(next: String) {
        typed = next.take(32)
        number?.text = typed
    }

    private fun key(label: String, press: () -> Unit) = AppText(context).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_PX, u * 6f)
        setTextColor(palette.ink)
        gravity = Gravity.CENTER
        background = face(palette.veil(28))
        setOnClickListener { press() }
    }

    private fun face(fill: Int) = GradientDrawable().apply {
        setColor(fill)
        setStroke(1, palette.veil(66))
    }

    private fun dial(number: String) {
        val clean = number.filter { it.isDigit() || it in "+*#,;" }
        if (clean.isEmpty()) return
        val sent = connected() != null && PhoneLink.dial(clean)
        message(context.getString(if (sent) R.string.phone_dialing else R.string.phone_no_phone))
    }

    // --- Kept up to date while showing ---

    private var watching = false

    private val reload = Runnable { load() }

    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        // A download changes hundreds of rows; they are read once it pauses.
        override fun onChange(selfChange: Boolean) {
            removeCallbacks(reload)
            postDelayed(reload, SETTLE_MILLIS)
        }
    }

    private fun watch() {
        if (watching || PhoneData.permissions.any { !PhoneData.allowed(context, it) }) return
        context.contentResolver.registerContentObserver(ContactsContract.AUTHORITY_URI, true, observer)
        context.contentResolver.registerContentObserver(CallLog.Calls.CONTENT_URI, true, observer)
        watching = true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        bluetooth.onReady = { if (isShown) title() }
        bluetooth.open()
    }

    override fun onDetachedFromWindow() {
        if (watching) context.contentResolver.unregisterContentObserver(observer)
        watching = false
        bluetooth.close()
        super.onDetachedFromWindow()
    }

    private fun px(units: Float) = (u * units).roundToInt()

    private companion object {
        const val HISTORY = 0
        const val FAVORITES = 1
        const val CONTACTS = 2
        const val KEYPAD = 3
        const val DEVICES = 4
        const val SETTLE_MILLIS = 1500L
    }
}

/**
 * The rows of a phone list, drawn as one view: only those on screen are painted, so a long
 * phonebook costs no more than a short one.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
private class PhoneList(context: Context, private val rows: List<PhoneRow>) : View(context) {
    private val metrics = ScreenMetrics(context)
    private val u = metrics.u
    private val height1 = metrics.rowHeight
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = resources.getFont(R.font.yoder_sans_regular) }
    private val line = Paint().apply { color = palette.rule }
    private val icons = HashMap<Int, Drawable>()
    private val visible = Rect()
    private var downAt = 0f

    init {
        setOnClickListener { rows.getOrNull((downAt / height1).toInt())?.pick?.invoke() }
        setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) downAt = event.y
            false
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), rows.size * height1 + 1)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.getClipBounds(visible)
        val first = (visible.top / height1).coerceAtLeast(0)
        val last = (visible.bottom / height1).coerceAtMost(rows.size - 1)
        for (index in first..last) draw(canvas, rows[index], (index * height1).toFloat())
        for (index in first..last + 1) canvas.drawRect(0f, (index * height1).toFloat(), width.toFloat(), index * height1 + 1f, line)
    }

    private fun draw(canvas: Canvas, row: PhoneRow, top: Float) {
        val middle = top + height1 / 2f
        var left = u * 3.7f
        val right = width - u * 2.7f
        if (row.icon != 0) {
            val icon = icons.getOrPut(row.icon) { context.getDrawable(row.icon)!!.mutate().apply { setTint(palette.icon) } }
            val size = (u * 5.6f).roundToInt()
            icon.setBounds(left.roundToInt(), (middle - size / 2f).roundToInt(), left.roundToInt() + size, (middle + size / 2f).roundToInt())
            icon.draw(canvas)
            left += size + u * 3f
        }
        var room = right - left
        if (row.aside.isNotEmpty()) {
            paint.textSize = u * 3.9f
            paint.color = palette.lit
            paint.textAlign = Paint.Align.RIGHT
            canvas.drawText(row.aside, right, middle - (paint.ascent() + paint.descent()) / 2, paint)
            room -= paint.measureText(row.aside) + u * 3f
        }
        paint.textSize = u * 5f
        paint.color = palette.ink
        paint.textAlign = if (row.centred) Paint.Align.CENTER else Paint.Align.LEFT
        val text = TextUtils.ellipsize(row.text, paint, room, TextUtils.TruncateAt.END).toString()
        canvas.drawText(text, if (row.centred) width / 2f else left, middle - (paint.ascent() + paint.descent()) / 2, paint)
    }
}
