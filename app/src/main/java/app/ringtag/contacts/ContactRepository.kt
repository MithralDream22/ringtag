package app.ringtag.contacts

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract.Contacts

data class ContactEntry(
    val id: Long,
    val name: String,
    val ringtone: Uri?,
    val hasPhone: Boolean,
)

class ContactRepository(context: Context) {
    private val context: Context = context.applicationContext

    fun hasPermissions(): Boolean = PERMISSIONS.all {
        context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
    }

    fun load(): List<ContactEntry> {
        val out = ArrayList<ContactEntry>()
        context.contentResolver.query(
            Contacts.CONTENT_URI,
            arrayOf(Contacts._ID, Contacts.DISPLAY_NAME_PRIMARY, Contacts.CUSTOM_RINGTONE, Contacts.HAS_PHONE_NUMBER),
            null,
            null,
            "${Contacts.DISPLAY_NAME_PRIMARY} COLLATE LOCALIZED ASC",
        )?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1)?.takeIf { it.isNotBlank() } ?: continue
                val ringtone = c.getString(2)?.takeIf { it.isNotBlank() }?.let(Uri::parse)
                out += ContactEntry(c.getLong(0), name, ringtone, c.getInt(3) > 0)
            }
        }
        return out
    }

    /** null = use the phone's default ringtone. */
    fun setRingtone(contactId: Long, uri: Uri?): Boolean {
        val values = ContentValues()
        if (uri == null) values.putNull(Contacts.CUSTOM_RINGTONE) else values.put(Contacts.CUSTOM_RINGTONE, uri.toString())
        return context.contentResolver.update(
            ContentUris.withAppendedId(Contacts.CONTENT_URI, contactId),
            values,
            null,
            null,
        ) > 0
    }

    companion object {
        val PERMISSIONS = arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS)
    }
}
