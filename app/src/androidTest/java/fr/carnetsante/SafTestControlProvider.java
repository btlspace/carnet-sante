package fr.carnetsante;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;

import java.io.File;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Test APK only, in the same process and UID as the document providers. The app cannot open a document provider before it holds
 * a grant on it ({@code MANAGE_DOCUMENTS} is {@code signature|role}, held neither by the app nor by the shell), and only the
 * provider's own UID can issue that grant: this unprotected provider does it, as the system picker would.
 * {@code call(method, arg = authority)}: {@code reset} empties the tree, {@code remove} deletes it (a folder deleted by the
 * user), {@code grant} grants the caller read, write and prefix access to the whole tree.
 *
 * <p>Pure Java on purpose: the test APK's process has no Kotlin stdlib.
 */
public class SafTestControlProvider extends ContentProvider {
    public static final String AUTHORITY = "fr.carnetsante.saftest.control";
    static final Set<String> AUTHORITIES = new HashSet<>(Arrays.asList("fr.carnetsante.saftest.renaming", "fr.carnetsante.saftest.plain"));

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if (arg == null) throw new IllegalArgumentException("Required value was null.");
        if (!AUTHORITIES.contains(arg)) throw new IllegalArgumentException("Unknown authority " + arg);
        String authority = arg;
        File base = TempDocumentsProvider.safBase(getContext(), authority);
        switch (method) {
            case "reset":
                TempDocumentsProvider.deleteRecursively(base);
                if (!base.mkdirs()) throw new IllegalStateException("Failed requirement.");
                break;
            case "remove":
                if (!TempDocumentsProvider.deleteRecursively(base)) throw new IllegalStateException("Failed requirement.");
                break;
            case "grant": {
                String caller = getCallingPackage();
                if (caller == null) throw new IllegalArgumentException("Required value was null.");
                getContext().grantUriPermission(
                    caller, DocumentsContract.buildTreeDocumentUri(authority, TempDocumentsProvider.ROOT),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
                break;
            }
            default:
                throw new IllegalArgumentException("Unknown method " + method);
        }
        return new Bundle();
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
