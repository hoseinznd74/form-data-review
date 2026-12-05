package com.example.revieweditor;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.util.Base64;
import androidx.activity.result.ActivityResult;
import androidx.documentfile.provider.DocumentFile;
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

@CapacitorPlugin(name = "Folder")
public class FolderPlugin extends Plugin {
    private static final int RW = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;

    @PluginMethod
    public void pick(PluginCall call) {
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

    private DocumentFile find(PluginCall c, boolean make) {
        DocumentFile d = DocumentFile.fromTreeUri(getContext(), Uri.parse(c.getString("uri")));
        String path = c.getString("path");
        if (path == null || path.isEmpty()) return d;
        String[] p = path.split("/");
        for (int k = 0; k < p.length && d != null; k++) {
            DocumentFile n = d.findFile(p[k]);
            if (n == null && make) n = (k < p.length - 1) ? d.createDirectory(p[k]) : d.createFile(mime(p[k]), p[k]);
            d = n;
        }
        return d;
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
            DocumentFile d = find(c, false);
            JSArray a = new JSArray();
            if (d != null && d.isDirectory()) for (DocumentFile f : d.listFiles()) if (f.isFile() && f.getName() != null) a.put(f.getName());
            JSObject o = new JSObject();
            o.put("names", a);
            c.resolve(o);
        } catch (Exception e) { c.reject(e.toString()); }
    }

    @PluginMethod
    public void read(PluginCall c) {
        try {
            DocumentFile f = find(c, false);
            JSObject o = new JSObject();
            if (f != null && f.isFile()) {
                try (InputStream in = getContext().getContentResolver().openInputStream(f.getUri());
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
            DocumentFile f = find(c, true);
            if (f == null) { c.reject("cannot create file"); return; }
            byte[] d = Base64.decode(c.getString("data"), Base64.DEFAULT);
            try (OutputStream o = getContext().getContentResolver().openOutputStream(f.getUri(), "wt")) { o.write(d); }
            c.resolve();
        } catch (Exception e) { c.reject(e.toString()); }
    }
}
