package com.winlator.autogame;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;

import com.winlator.core.FileUtils;
import com.winlator.core.ZipUtils;

import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry;
import org.apache.commons.compress.archivers.sevenz.SevenZFile;

import com.github.junrar.Archive;
import com.github.junrar.exception.RarException;
import com.github.junrar.rarfile.FileHeader;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

// Extracts game archives in-app: .zip (upstream ZipUtils), .7z
// (Apache Commons Compress, already an upstream dependency) and
// .rar (junrar — RAR 2-4 only). RAR 5 and password-protected RARs
// cannot be opened in-app; those fail with a clear message instead
// of silently doing nothing. Also copies an unpacked game folder
// (picked with the system folder picker) into the working folder.
public class ArchiveExtractor {
    public static class Result {
        public boolean ok = false;
        public String error = "";
        public static Result ok() {
            Result r = new Result();
            r.ok = true;
            return r;
        }
        public static Result fail(String error) {
            Result r = new Result();
            r.error = error;
            return r;
        }
    }

    public static class FolderInfo {
        public String name = "";
        public long sizeBytes = -1;
        public int fileCount = 0;
    }

    // "zip", "rar", "7z", or null when the name is none of those.
    public static String archiveKind(String name) {
        if (name == null) return null;
        String n = name.toLowerCase();
        if (n.endsWith(".zip")) return "zip";
        if (n.endsWith(".rar")) return "rar";
        if (n.endsWith(".7z")) return "7z";
        return null;
    }

    public static boolean isArchiveName(String name) {
        return archiveKind(name) != null;
    }

    // Extract any supported archive into destDir (emptied first).
    // Never throws: every failure comes back as Result.error.
    public static Result extractArchive(File archive, File destDir) {
        String kind = archiveKind(archive.getName());
        if (kind == null) return Result.fail("That file is not a ZIP, RAR or 7z file.");
        if (destDir.isDirectory()) FileUtils.delete(destDir);
        destDir.mkdirs();
        try {
            if (kind.equals("zip")) {
                boolean ok = ZipUtils.extract(archive, destDir);
                return ok ? Result.ok() : Result.fail("Zip extract failed — the zip file looks broken.");
            }
            if (kind.equals("7z")) return extract7z(archive, destDir);
            return extractRar(archive, destDir);
        }
        catch (Exception e) {
            return Result.fail("Extract failed: " + e.getMessage());
        }
    }

    private static Result extract7z(File archive, File destDir) {
        try (SevenZFile sevenZ = new SevenZFile(archive)) {
            SevenZArchiveEntry entry;
            byte[] buf = new byte[8192];
            while ((entry = sevenZ.getNextEntry()) != null) {
                File out = safeDest(destDir, entry.getName());
                if (out == null) continue; // skips entries escaping destDir
                if (entry.isDirectory()) {
                    out.mkdirs();
                    continue;
                }
                File parent = out.getParentFile();
                if (parent != null) parent.mkdirs();
                try (InputStream in = sevenZ.getInputStream(entry);
                     OutputStream outStream = new FileOutputStream(out)) {
                    int n;
                    while ((n = in.read(buf)) != -1) outStream.write(buf, 0, n);
                }
            }
            return Result.ok();
        }
        catch (Exception e) {
            return Result.fail("7z extract failed: " + e.getMessage());
        }
    }

    private static Result extractRar(File archive, File destDir) {
        if (isRar5(archive)) {
            return Result.fail("This RAR is version 5 — the app cannot open it. "
                + "Re-pack the game as ZIP or 7z, or extract it on the PC first.");
        }
        try (Archive rar = new Archive(archive)) {
            if (rar.isPasswordProtected()) {
                return Result.fail("This RAR needs a password — the app cannot open it. "
                    + "Extract it first (with the password) and add the folder instead.");
            }
            List<FileHeader> headers = rar.getFileHeaders();
            if (headers == null || headers.isEmpty()) {
                return Result.fail("RAR is empty — nothing to extract.");
            }
            for (FileHeader header : headers) {
                if (!header.isFileHeader()) continue;
                File out = safeDest(destDir, header.getFileNameString());
                if (out == null) continue; // skips entries escaping destDir
                if (header.isDirectory()) {
                    out.mkdirs();
                    continue;
                }
                File parent = out.getParentFile();
                if (parent != null) parent.mkdirs();
                try (OutputStream outStream = new FileOutputStream(out)) {
                    rar.extractFile(header, outStream);
                }
            }
            return Result.ok();
        }
        catch (RarException e) {
            return Result.fail("RAR extract failed: " + e.getMessage());
        }
        catch (Exception e) {
            return Result.fail("RAR extract failed: " + e.getMessage());
        }
    }

    // RAR 5 signature: 52 61 72 21 1A 07 01 00 ("Rar!" + version 5).
    // RAR 4 is the same with 00 as the last byte.
    public static boolean isRar5(File archive) {
        try (FileInputStream in = new FileInputStream(archive)) {
            byte[] magic = new byte[8];
            int read = 0;
            while (read < 8) {
                int r = in.read(magic, read, 8 - read);
                if (r < 0) break;
                read += r;
            }
            return read == 8
                && magic[0] == 0x52 && magic[1] == 0x61 && magic[2] == 0x72 && magic[3] == 0x21
                && magic[4] == 0x1A && magic[5] == 0x07 && magic[6] == 0x01 && magic[7] == 0x00;
        }
        catch (Exception e) {
            return false;
        }
    }

    // Rejects archive entries that would escape destDir ("../").
    private static File safeDest(File destDir, String entryName) {
        if (entryName == null || entryName.isEmpty()) return null;
        try {
            File dest = new File(destDir, entryName.replace('\\', '/'));
            String destPath = dest.getCanonicalPath();
            String basePath = destDir.getCanonicalPath();
            if (!destPath.startsWith(basePath + File.separator) && !destPath.equals(basePath)) return null;
            return dest;
        }
        catch (Exception e) {
            return null;
        }
    }

    // Size of a picked file (content:// or file://), -1 if unknown.
    public static long querySize(Context context, Uri uri) {
        if (uri == null) return -1;
        if ("file".equals(uri.getScheme())) {
            try {
                File f = new File(uri.getPath());
                return f.isFile() ? f.length() : -1;
            }
            catch (Exception e) {
                return -1;
            }
        }
        Cursor cursor = null;
        try {
            cursor = context.getContentResolver().query(uri,
                new String[]{OpenableColumns.SIZE}, null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (idx >= 0) return cursor.getLong(idx);
            }
        }
        catch (Exception e) {}
        finally {
            if (cursor != null) cursor.close();
        }
        return -1;
    }

    // Display name of a picked file, null if unknown.
    public static String queryDisplayName(Context context, Uri uri) {
        if (uri == null) return null;
        Cursor cursor = null;
        try {
            cursor = context.getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) return cursor.getString(idx);
            }
        }
        catch (Exception e) {}
        finally {
            if (cursor != null) cursor.close();
        }
        return null;
    }

    // Info about a picked folder (ACTION_OPEN_DOCUMENT_TREE result):
    // its display name and the total size of all files inside.
    public static FolderInfo inspectFolder(Context context, Uri treeUri) {
        FolderInfo info = new FolderInfo();
        if (treeUri == null) return info;
        try {
            String treeDocId = DocumentsContract.getTreeDocumentId(treeUri);
            Uri rootDoc = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId);
            String name = queryDisplayName(context, rootDoc);
            if (name != null && !name.isEmpty()) info.name = name;
            if (info.name.isEmpty()) {
                int cut = treeDocId.lastIndexOf(':');
                info.name = cut >= 0 ? treeDocId.substring(cut + 1) : treeDocId;
                int slash = info.name.lastIndexOf('/');
                if (slash >= 0) info.name = info.name.substring(slash + 1);
            }
            long total = 0;
            int[] countOut = new int[]{0};
            total = sumTreeSize(context.getContentResolver(), treeUri, treeDocId, countOut);
            info.sizeBytes = total;
            info.fileCount = countOut[0];
        }
        catch (Exception e) {
            info.sizeBytes = -1;
        }
        return info;
    }

    // Recursive size sum over a document tree. Returns -1 if any
    // file's size is unknown. countOut[0] receives the file count.
    private static long sumTreeSize(ContentResolver resolver, Uri treeUri, String parentDocId, int[] countOut) {
        long total = 0;
        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId);
        Cursor cursor = null;
        try {
            cursor = resolver.query(childrenUri, new String[]{
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE}, null, null, null);
            if (cursor == null) return -1;
            int idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID);
            int mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE);
            int sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE);
            while (cursor.moveToNext()) {
                String docId = idIdx >= 0 ? cursor.getString(idIdx) : null;
                if (docId == null) continue;
                String mime = mimeIdx >= 0 ? cursor.getString(mimeIdx) : null;
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                    long sub = sumTreeSize(resolver, treeUri, docId, countOut);
                    if (sub < 0) return -1;
                    total += sub;
                }
                else {
                    long size = sizeIdx >= 0 ? cursor.getLong(sizeIdx) : -1;
                    if (size < 0) return -1;
                    total += size;
                    countOut[0]++;
                }
            }
        }
        catch (Exception e) {
            return -1;
        }
        finally {
            if (cursor != null) cursor.close();
        }
        return total;
    }

    // Copies a picked folder tree into destDir (emptied first).
    // The game files are then used directly — no archive step.
    public static Result copyFolderTree(Context context, Uri treeUri, File destDir) {
        if (destDir.isDirectory()) FileUtils.delete(destDir);
        destDir.mkdirs();
        try {
            String treeDocId = DocumentsContract.getTreeDocumentId(treeUri);
            boolean ok = copyTreeLevel(context.getContentResolver(), treeUri, treeDocId, destDir);
            return ok ? Result.ok() : Result.fail("Could not copy the game folder — pick it again.");
        }
        catch (Exception e) {
            return Result.fail("Could not copy the game folder: " + e.getMessage());
        }
    }

    private static boolean copyTreeLevel(ContentResolver resolver, Uri treeUri, String parentDocId, File destDir) {
        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId);
        Cursor cursor = null;
        try {
            cursor = resolver.query(childrenUri, new String[]{
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE}, null, null, null);
            if (cursor == null) return false;
            int idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID);
            int nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME);
            int mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE);
            byte[] buf = new byte[8192];
            while (cursor.moveToNext()) {
                String docId = idIdx >= 0 ? cursor.getString(idIdx) : null;
                String name = nameIdx >= 0 ? cursor.getString(nameIdx) : null;
                if (docId == null || name == null || name.isEmpty()) continue;
                String mime = mimeIdx >= 0 ? cursor.getString(mimeIdx) : null;
                File out = safeDest(destDir, name);
                if (out == null) continue;
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                    out.mkdirs();
                    if (!copyTreeLevel(resolver, treeUri, docId, out)) return false;
                }
                else {
                    Uri fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId);
                    try (InputStream in = resolver.openInputStream(fileUri);
                         OutputStream outStream = new FileOutputStream(out)) {
                        if (in == null) return false;
                        int n;
                        while ((n = in.read(buf)) != -1) outStream.write(buf, 0, n);
                    }
                }
            }
            return true;
        }
        catch (Exception e) {
            return false;
        }
        finally {
            if (cursor != null) cursor.close();
        }
    }
}
