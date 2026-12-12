package com.navyasree.nsw.app;

import android.app.Activity;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.DocumentsContract;

import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/** Where designs are written, and how they are shared or saved. */
final class Files {
    private Files() {}

    static String safeName(String s) {
        String n = s.trim().replaceAll("[^\\p{L}\\p{N} ._-]", "").replaceAll("\\s+", "_");
        if (n.isEmpty()) n = "design";
        return n.length() > 40 ? n.substring(0, 40) : n;
    }

    /** App-private folder for one design (shared through the FileProvider). */
    static File designDir(Context ctx, String name) {
        File d = new File(new File(ctx.getFilesDir(), "designs"), name);
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    static String mime(File f) {
        String n = f.getName().toLowerCase();
        if (n.endsWith(".pdf")) return "application/pdf";
        if (n.endsWith(".png")) return "image/png";
        return "application/octet-stream";
    }

    static void share(Activity a, List<File> files, String title) {
        if (files.isEmpty()) return;
        ArrayList<Uri> uris = new ArrayList<>();
        for (File f : files) uris.add(FileProvider.getUriForFile(a, a.getPackageName() + ".files", f));
        Intent i;
        if (uris.size() == 1) {
            i = new Intent(Intent.ACTION_SEND);
            i.setType(mime(files.get(0)));
            i.putExtra(Intent.EXTRA_STREAM, uris.get(0));
        } else {
            i = new Intent(Intent.ACTION_SEND_MULTIPLE);
            i.setType("*/*");
            i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        }
        ClipData clip = ClipData.newRawUri(title, uris.get(0));
        for (int k = 1; k < uris.size(); k++) clip.addItem(new ClipData.Item(uris.get(k)));
        i.setClipData(clip);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        a.startActivity(Intent.createChooser(i, title));
    }

    /** Copies files into a sub-folder of a folder the user picked (Storage Access Framework). */
    static Uri saveToTree(Context ctx, Uri tree, String folderName, List<File> files) throws IOException {
        ContentResolver cr = ctx.getContentResolver();
        Uri root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        Uri dir = DocumentsContract.createDocument(cr, root, DocumentsContract.Document.MIME_TYPE_DIR, folderName);
        if (dir == null) throw new IOException("Could not create folder " + folderName);
        for (File f : files) {
            Uri doc = DocumentsContract.createDocument(cr, dir, mime(f), f.getName());
            if (doc == null) throw new IOException("Could not create " + f.getName());
            try (InputStream in = new FileInputStream(f); OutputStream out = cr.openOutputStream(doc)) {
                if (out == null) throw new IOException("Could not write " + f.getName());
                byte[] buf = new byte[1 << 16];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
        }
        return dir;
    }
}
