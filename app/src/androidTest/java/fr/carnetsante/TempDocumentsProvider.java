package fr.carnetsante;

import android.content.Context;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract.Document;
import android.provider.DocumentsContract.Root;
import android.provider.DocumentsProvider;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.Arrays;
import java.util.Comparator;

/**
 * A document provider over a temp directory of the test APK, like the platform's file system provider: document ids are
 * {@code root/...} paths, a name that exists already is de-duplicated to {@code name (1)}, rename is offered only when
 * {@code renames}, and a deleted directory answers {@link FileNotFoundException}. It runs in the test APK's process, under its
 * own UID, and is protected by {@code MANAGE_DOCUMENTS} like every document provider: the app reaches it only through the grant
 * of {@link SafTestControlProvider}.
 *
 * <p>Pure Java on purpose: the test APK's process has no Kotlin stdlib (AGP strips it from the test APK), and providers are
 * installed as soon as that process starts.
 */
public abstract class TempDocumentsProvider extends DocumentsProvider {
    public static final String ROOT = "root";
    static final String[] ROOT_COLUMNS = {Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE, Root.COLUMN_FLAGS};
    static final String[] DOCUMENT_COLUMNS = {Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
        Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS, Document.COLUMN_SIZE};

    /** The directory behind the test document provider of {@code authority}, in the test APK's own files. */
    public static File safBase(Context context, String authority) {
        return new File(context.getFilesDir(), "saf-" + authority);
    }

    private final boolean renames;
    private String authority;

    protected TempDocumentsProvider(boolean renames) {
        this.renames = renames;
    }

    private File base() {
        return safBase(getContext(), authority);
    }

    @Override
    public void attachInfo(Context context, ProviderInfo info) {
        authority = info.authority;
        super.attachInfo(context, info);
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    private File file(String id) {
        if (!(id.equals(ROOT) || id.startsWith(ROOT + "/"))) throw new IllegalArgumentException("Bad id " + id);
        return id.equals(ROOT) ? base() : new File(base(), id.substring(ROOT.length() + 1));
    }

    private String idOf(File file) {
        File base = base();
        if (file.equals(base)) return ROOT;
        return ROOT + "/" + file.getPath().substring(base.getPath().length() + 1);
    }

    private static File unique(File parent, String name) {
        File f = new File(parent, name);
        int n = 1;
        while (f.exists()) f = new File(parent, name + " (" + (n++) + ")");
        return f;
    }

    private void row(MatrixCursor cursor, File f) {
        int rename = renames ? Document.FLAG_SUPPORTS_RENAME : 0;
        int flags = Document.FLAG_SUPPORTS_DELETE | rename
            | (f.isDirectory() ? Document.FLAG_DIR_SUPPORTS_CREATE : Document.FLAG_SUPPORTS_WRITE);
        cursor.newRow()
            .add(Document.COLUMN_DOCUMENT_ID, idOf(f))
            .add(Document.COLUMN_DISPLAY_NAME, f.equals(base()) ? "Carnet" : f.getName())
            .add(Document.COLUMN_MIME_TYPE, f.isDirectory() ? Document.MIME_TYPE_DIR : "application/octet-stream")
            .add(Document.COLUMN_LAST_MODIFIED, f.lastModified())
            .add(Document.COLUMN_FLAGS, flags)
            .add(Document.COLUMN_SIZE, f.length());
    }

    @Override
    public Cursor queryRoots(String[] projection) throws FileNotFoundException {
        MatrixCursor cursor = new MatrixCursor(projection != null ? projection : ROOT_COLUMNS);
        cursor.newRow()
            .add(Root.COLUMN_ROOT_ID, ROOT)
            .add(Root.COLUMN_DOCUMENT_ID, ROOT)
            .add(Root.COLUMN_TITLE, "Test")
            .add(Root.COLUMN_FLAGS, Root.FLAG_SUPPORTS_CREATE | Root.FLAG_SUPPORTS_IS_CHILD);
        return cursor;
    }

    @Override
    public Cursor queryDocument(String documentId, String[] projection) throws FileNotFoundException {
        File f = file(documentId);
        if (!f.exists()) throw new FileNotFoundException(documentId);
        MatrixCursor cursor = new MatrixCursor(projection != null ? projection : DOCUMENT_COLUMNS);
        row(cursor, f);
        return cursor;
    }

    @Override
    public Cursor queryChildDocuments(String parentDocumentId, String[] projection, String sortOrder) throws FileNotFoundException {
        File dir = file(parentDocumentId);
        File[] children = dir.listFiles();
        if (children == null) throw new FileNotFoundException(parentDocumentId);
        Arrays.sort(children, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return a.getName().compareTo(b.getName());
            }
        });
        MatrixCursor cursor = new MatrixCursor(projection != null ? projection : DOCUMENT_COLUMNS);
        for (File child : children) row(cursor, child);
        return cursor;
    }

    @Override
    public ParcelFileDescriptor openDocument(String documentId, String mode, CancellationSignal signal) throws FileNotFoundException {
        return ParcelFileDescriptor.open(file(documentId), ParcelFileDescriptor.parseMode(mode));
    }

    @Override
    public String createDocument(String parentDocumentId, String mimeType, String displayName) throws FileNotFoundException {
        File f = unique(file(parentDocumentId), displayName);
        try {
            boolean created = Document.MIME_TYPE_DIR.equals(mimeType) ? f.mkdir() : f.createNewFile();
            if (!created) throw new IllegalStateException("Failed requirement.");
        } catch (IOException e) {
            throw new IllegalStateException("Failed requirement.", e);
        }
        return idOf(f);
    }

    @Override
    public String renameDocument(String documentId, String displayName) throws FileNotFoundException {
        if (!renames) throw new UnsupportedOperationException("Rename not supported");
        File f = file(documentId);
        File to = unique(f.getParentFile(), displayName);
        if (!f.renameTo(to)) throw new IllegalStateException("Failed requirement.");
        return idOf(to);
    }

    @Override
    public void deleteDocument(String documentId) throws FileNotFoundException {
        if (!deleteRecursively(file(documentId))) throw new IllegalStateException("Failed requirement.");
    }

    @Override
    public boolean isChildDocument(String parentDocumentId, String documentId) {
        return documentId.startsWith(parentDocumentId + "/");
    }

    /** Like Kotlin's {@code File.deleteRecursively}: true when nothing is left (a missing file is already deleted). */
    static boolean deleteRecursively(File f) {
        if (!f.exists()) return true;
        boolean ok = true;
        File[] children = f.listFiles();
        if (children != null) {
            for (File child : children) {
                if (!deleteRecursively(child)) ok = false;
            }
        }
        return f.delete() && ok;
    }
}
