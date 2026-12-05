package com.example.revieweditor;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.util.Base64;
import androidx.activity.result.ActivityResult;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.ActivityCallback;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.Map;

@CapacitorPlugin(name = "Folder")
public class FolderPlugin extends Plugin {
    private static final int RW = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
    private static final String DIR = DocumentsContract.Document.MIME_TYPE_DIR;
    // directory listing cache: one query per folder instead of one per file
    private final HashMap<String, HashMap<String, String[]>> cache = new HashMap<>();

    @PluginMethod
    public void pick(PluginCall call) {
        cache.clear();
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(RW | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(call, i, "picked");
    }

    @ActivityCallback
    private void picked(PluginCall call, ActivityResult r) {
        if (call == null) return;
        if (r.getResultCode() != Activity.RESULT_OK || r.getData() == null) { call.reject("cancelled"); return; }
        Uri u = r.getData().getData();
        getContext().getContentResolver().takePersistableUriPermission(u, RW);
        JSObject o = new JSObject();
        o.put("uri", u.toString());
        call.resolve(o);
    }

    private Map<String, String[]> children(Uri tree, String dirId) {
        String key = tree + "|" + dirId;
        HashMap<String, String[]> m = cache.get(key);
        if (m != null) return m;
        m = new HashMap<>();
        Uri q = DocumentsContract.buildChildDocumentsUriUsingTree(tree, dirId);
        String[] proj = {DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE};
        try (Cursor c = getContext().getContentResolver().query(q, proj, null, null, null)) {
            while (c != null && c.moveToNext()) m.put(c.getString(1), new String[]{c.getString(0), c.getString(2)});
        }
        cache.put(key, m);
        return m;
    }

    private String[] resolve(Uri tree, String path, boolean make) {
        String[] cur = {DocumentsContract.getTreeDocumentId(tree), DIR};
        if (path == null || path.isEmpty()) return cur;
        String[] p = path.split("/");
        for (int k = 0; k < p.length; k++) {
            Map<String, String[]> ch = children(tree, cur[0]);
            String[] n = ch.get(p[k]);
            if (n == null) {
                if (!make) return null;
                String mime = k < p.length - 1 ? DIR : mime(p[k]);
                Uri u = null;
                try {
                    u = DocumentsContract.createDocument(getContext().getContentResolver(),
                            DocumentsContract.buildDocumentUriUsingTree(tree, cur[0]), mime, p[k]);
                } catch (Exception e) { return null; }
                if (u == null) return null;
                n = new String[]{DocumentsContract.getDocumentId(u), mime};
                ch.put(p[k], n);
            }
            cur = n;
        }
        return cur;
    }

    private String mime(String n) {
        n = n.toLowerCase();
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".webp")) return "image/webp";
        if (n.endsWith(".json")) return "application/json";
        return "application/octet-stream";
    }

    @PluginMethod
    public void list(PluginCall c) {
        try {
            Uri tree = Uri.parse(c.getString("uri"));
            String[] d = resolve(tree, c.getString("path"), false);
            JSArray a = new JSArray();
            if (d != null && DIR.equals(d[1]))
                for (Map.Entry<String, String[]> e : children(tree, d[0]).entrySet())
                    if (!DIR.equals(e.getValue()[1])) a.put(e.getKey());
            JSObject o = new JSObject();
            o.put("names", a);
            c.resolve(o);
        } catch (Exception e) { c.reject(e.toString()); }
    }

    @PluginMethod
    public void read(PluginCall c) {
        try {
            Uri tree = Uri.parse(c.getString("uri"));
            String[] f = resolve(tree, c.getString("path"), false);
            JSObject o = new JSObject();
            if (f != null && !DIR.equals(f[1])) {
                Uri u = DocumentsContract.buildDocumentUriUsingTree(tree, f[0]);
                try (InputStream in = getContext().getContentResolver().openInputStream(u);
                     ByteArrayOutputStream b = new ByteArrayOutputStream()) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
                    o.put("data", Base64.encodeToString(b.toByteArray(), Base64.NO_WRAP));
                }
            }
            c.resolve(o);
        } catch (Exception e) { c.reject(e.toString()); }
    }

    @PluginMethod
    public void write(PluginCall c) {
        try {
            Uri tree = Uri.parse(c.getString("uri"));
            String[] f = resolve(tree, c.getString("path"), true);
            if (f == null) { c.reject("cannot create file"); return; }
            byte[] d = Base64.decode(c.getString("data"), Base64.DEFAULT);
            Uri u = DocumentsContract.buildDocumentUriUsingTree(tree, f[0]);
            try (OutputStream o = getContext().getContentResolver().openOutputStream(u, "wt")) { o.write(d); }
            c.resolve();
        } catch (Exception e) { c.reject(e.toString()); }
    }
}
