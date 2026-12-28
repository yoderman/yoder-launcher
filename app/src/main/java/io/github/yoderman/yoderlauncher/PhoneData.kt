package io.github.yoderman.yoderlauncher

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog
import android.provider.ContactsContract
import android.util.Log

class Contact(val name: String, val numbers: List<PhoneNumber>)

class PhoneNumber(val number: String, val type: CharSequence)

/** One line of history: [count] calls of one kind with one number, one after another. */
class Call(val number: String, val name: String?, val kind: Int, val time: Long, var count: Int = 1)

/**
 * The phonebook and call history. The unit's hands-free side copies the phone's into Android's own,
 * under an account of its own; elsewhere the device's contacts stand in.
 */
object PhoneData {
    private const val ACCOUNT = "com.android.bluetooth.pbapsink"
    private const val HISTORY = 30 // As many as the reference keeps.

    val permissions = arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.READ_CALL_LOG)

    fun allowed(context: Context, permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    fun contacts(context: Context): List<Contact> {
        if (!allowed(context, Manifest.permission.READ_CONTACTS)) return emptyList()
        return query(context, "$ACCOUNT_TYPE=?", arrayOf(ACCOUNT)).ifEmpty { query(context, null, null) }
    }

    private const val ACCOUNT_TYPE = ContactsContract.RawContacts.ACCOUNT_TYPE

    private fun query(context: Context, selection: String?, arguments: Array<String>?): List<Contact> {
        val phone = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val columns = arrayOf(
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            ContactsContract.Contacts.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.TYPE,
            ContactsContract.CommonDataKinds.Phone.LABEL,
        )
        val people = LinkedHashMap<Long, Pair<String, MutableList<PhoneNumber>>>()
        try {
            context.contentResolver.query(
                phone, columns, selection, arguments, "${ContactsContract.Contacts.SORT_KEY_PRIMARY} COLLATE LOCALIZED",
            )?.use { rows ->
                while (rows.moveToNext()) {
                    val number = rows.getString(2) ?: continue
                    val person = people.getOrPut(rows.getLong(0)) { (rows.getString(1) ?: number) to mutableListOf() }
                    if (person.second.any { digits(it.number) == digits(number) }) continue
                    val type = ContactsContract.CommonDataKinds.Phone.getTypeLabel(
                        context.resources, rows.getInt(3), rows.getString(4) ?: "",
                    )
                    person.second += PhoneNumber(number, type)
                }
            }
        } catch (e: RuntimeException) {
            Log.w("PhoneData", "Contacts", e)
        }
        return people.values.map { Contact(it.first, it.second) }
    }

    @SuppressLint("MissingPermission") // Checked first.
    fun history(context: Context, contacts: List<Contact>): List<Call> {
        if (!allowed(context, Manifest.permission.READ_CALL_LOG)) return emptyList()
        // The unit's entries carry no names, so they are looked up by number.
        val names = HashMap<String, String>()
        for (contact in contacts) for (number in contact.numbers) names[digits(number.number)] = contact.name
        val columns = arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.TYPE, CallLog.Calls.DATE)
        val calls = mutableListOf<Call>()
        try {
            context.contentResolver.query(CallLog.Calls.CONTENT_URI, columns, null, null, "${CallLog.Calls.DATE} DESC")?.use { rows ->
                while (rows.moveToNext() && calls.size <= HISTORY) {
                    val number = rows.getString(0).orEmpty()
                    val name = rows.getString(1)?.takeIf { it.isNotBlank() } ?: names[digits(number)]
                    val kind = rows.getInt(2)
                    val last = calls.lastOrNull()
                    if (last != null && last.kind == kind && digits(last.number) == digits(number)) {
                        last.count++
                    } else {
                        calls += Call(number, name, kind, rows.getLong(3))
                    }
                }
            }
        } catch (e: RuntimeException) {
            Log.w("PhoneData", "History", e)
        }
        return calls.take(HISTORY)
    }

    /** What two ways of writing one number have in common. */
    fun digits(number: String) = number.filter { it.isDigit() }.takeLast(10)

    // Favorites are this app's own: the phone's copy can't be starred.

    fun favorites(context: Context): List<Pair<String, String>> = preferences(context).getStringSet(FAVORITES, null).orEmpty()
        .mapNotNull { it.split('\n').takeIf { parts -> parts.size == 2 }?.let { parts -> parts[0] to parts[1] } }
        .sortedBy { it.first.lowercase() }

    fun isFavorite(context: Context, contact: Contact) = favorites(context).any { it.first == contact.name }

    /** Adds or removes every number of a contact. */
    fun setFavorite(context: Context, contact: Contact, on: Boolean) {
        val kept = preferences(context).getStringSet(FAVORITES, null).orEmpty()
            .filterNot { it.substringBefore('\n') == contact.name }.toMutableSet()
        if (on) contact.numbers.forEach { kept += "${contact.name}\n${it.number}" }
        preferences(context).edit().putStringSet(FAVORITES, kept).apply()
    }

    private fun preferences(context: Context) = context.getSharedPreferences("phone", Context.MODE_PRIVATE)

    private const val FAVORITES = "favorites"
}
