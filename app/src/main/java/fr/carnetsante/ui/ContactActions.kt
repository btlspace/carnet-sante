package fr.carnetsante.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.provider.ContactsContract
import androidx.core.content.FileProvider
import fr.carnetsante.core.ContactCard
import fr.carnetsante.core.DirectoryItem
import fr.carnetsante.core.DirectoryKind
import fr.carnetsante.core.newId
import java.io.File

/**
 * What a practitioner's or a facility's card hands to other apps: its vCard to share, or a new contact of the phone
 * filled with its coordinates. Neither carries the notes nor the records that name the card.
 */
object ContactActions {
    /**
     * Shares the card's vCard (« Dr Martin.vcf ») through the share sheet. The file is written in the exports cache,
     * emptied after [fr.carnetsante.ExportFiles.KEEP_MILLIS]. False when no app can receive it.
     */
    fun share(context: Context, item: DirectoryItem): Boolean {
        val text = ContactCard.of(item) ?: return false
        val file = File(context.cacheDir, "exports/${newId()}/${ContactCard.fileName(item)}")
        file.parentFile!!.mkdirs(); file.writeText(text, Charsets.UTF_8)
        fr.carnetsante.ExportFiles.scheduleSweep(context)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.exports", file)
        val send = Intent(Intent.ACTION_SEND).setType("text/x-vcard").putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).also { it.clipData = ClipData.newRawUri(item.name, uri) }
        return start(context, Intent.createChooser(send, "Partager la fiche"))
    }

    /** Opens the phone's contacts on a new contact filled with the card's coordinates, to check and save there. */
    fun addToContacts(context: Context, item: DirectoryItem): Boolean {
        if (item.kind == DirectoryKind.MEDICATION) return false
        val practitioner = item.kind == DirectoryKind.PRACTITIONER
        val insert = Intent(ContactsContract.Intents.Insert.ACTION).setType(ContactsContract.RawContacts.CONTENT_TYPE)
            .putExtra(ContactsContract.Intents.Insert.NAME, item.name)
        val company = if (practitioner) item.organization else item.name
        if (company.isNotBlank()) insert.putExtra(ContactsContract.Intents.Insert.COMPANY, company)
        val title = if (practitioner) item.specialty else item.organizationType
        if (title.isNotBlank()) insert.putExtra(ContactsContract.Intents.Insert.JOB_TITLE, title)
        if (item.phone.isNotBlank()) insert.putExtra(ContactsContract.Intents.Insert.PHONE, item.phone)
            .putExtra(ContactsContract.Intents.Insert.PHONE_TYPE, ContactsContract.CommonDataKinds.Phone.TYPE_WORK)
        if (item.email.isNotBlank()) insert.putExtra(ContactsContract.Intents.Insert.EMAIL, item.email)
            .putExtra(ContactsContract.Intents.Insert.EMAIL_TYPE, ContactsContract.CommonDataKinds.Email.TYPE_WORK)
        if (item.address.isNotBlank()) insert.putExtra(ContactsContract.Intents.Insert.POSTAL, item.address)
            .putExtra(ContactsContract.Intents.Insert.POSTAL_TYPE, ContactsContract.CommonDataKinds.StructuredPostal.TYPE_WORK)
        // The website has no extra of its own: it goes as a data row.
        if (item.website.isNotBlank()) insert.putParcelableArrayListExtra(ContactsContract.Intents.Insert.DATA, arrayListOf(ContentValues().apply {
            put(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Website.CONTENT_ITEM_TYPE)
            put(ContactsContract.CommonDataKinds.Website.URL, item.website)
            put(ContactsContract.CommonDataKinds.Website.TYPE, ContactsContract.CommonDataKinds.Website.TYPE_WORK)
        }))
        return start(context, insert)
    }

    private fun start(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent); true
    } catch (e: ActivityNotFoundException) { false }
}
