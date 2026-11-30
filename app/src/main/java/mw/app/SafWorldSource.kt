package mw.app

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import mw.core.WorldSource
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.nio.channels.SeekableByteChannel

/** Reads a world straight from a folder picked with the Storage Access Framework (no copying). */
class SafWorldSource(private val ctx: Context, private val tree: Uri) : WorldSource {
    private val rootId: String = DocumentsContract.getTreeDocumentId(tree)
    private val kids = HashMap<String, Map<String, String>>()

    @Synchronized
    private fun docId(path: String): String? {
        if (path.isEmpty()) return rootId
        val i = path.lastIndexOf('/')
        val parent = if (i < 0) "" else path.substring(0, i)
        return children(parent)[path.substring(i + 1)]
    }

    @Synchronized
    private fun children(dir: String): Map<String, String> {
        val cached = kids[dir]
        if (cached != null) return cached
        val m = HashMap<String, String>()
        val id = docId(dir)
        if (id != null) {
            val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
            val cols = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME
            )
            ctx.contentResolver.query(uri, cols, null, null, null)?.use { c ->
                while (c.moveToNext()) m[c.getString(1)] = c.getString(0)
            }
        }
        kids[dir] = m
        return m
    }

    private fun uriOf(path: String): Uri {
        val id = docId(path) ?: throw FileNotFoundException(path)
        return DocumentsContract.buildDocumentUriUsingTree(tree, id)
    }

    override fun list(dir: String): MutableList<String> = ArrayList(children(dir).keys)

    override fun exists(path: String): Boolean = docId(path) != null

    override fun openChannel(path: String): SeekableByteChannel {
        val pfd = ctx.contentResolver.openFileDescriptor(uriOf(path), "r")
            ?: throw IOException("Не удалось открыть $path")
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).channel
    }

    override fun openStream(path: String): InputStream =
        ctx.contentResolver.openInputStream(uriOf(path)) ?: throw IOException("Не удалось открыть $path")
}
