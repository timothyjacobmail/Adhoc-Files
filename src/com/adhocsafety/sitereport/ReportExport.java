package com.adhocsafety.sitereport;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import java.io.*;
import java.util.*;
import org.json.JSONObject;

final class ReportExport {
    static final String PDF = "application/pdf";
    static final String DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
    final ArrayList<Uri> files = new ArrayList<>();
    final ArrayList<String> types = new ArrayList<>();
    String base;

    void save(Context context, Uri tree, JSONObject report, File attachments, boolean pdf, boolean word) throws IOException {
        ContentResolver resolver = context.getContentResolver();
        String id = DocumentsContract.getTreeDocumentId(tree);
        Uri folder = DocumentsContract.buildDocumentUriUsingTree(tree,id);
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree,id);
        Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        try (Cursor c = resolver.query(children,new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME},null,null,null)) {
            if (c == null) throw new IOException("Choose another export folder.");
            while (c.moveToNext()) names.add(c.getString(0));
        }
        String name = ReportData.text(report,"Facility / building name");
        if (name.isEmpty()) name = ReportData.text(report,"Client name");
        name = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]","-");
        if (name.codePointCount(0,name.length()) > 50) name = name.substring(0,name.offsetByCodePoints(0,50));
        String stem = name.isEmpty() ? "Site report" : "Site report - "+name;
        base = stem;
        for (int n = 2; names.contains(base+".pdf") || names.contains(base+".docx"); n++)
            base = stem+" ("+n+")";
        if (pdf) types.add(PDF);
        if (word) types.add(DOCX);
        ArrayList<File> staged = new ArrayList<>();
        try {
            for (String type : types) {
                File file = File.createTempFile("report-", ".tmp", context.getCacheDir());
                staged.add(file);
                try (OutputStream out = new BufferedOutputStream(new FileOutputStream(file))) {
                    if (PDF.equals(type)) ReportPdf.write(context, report, attachments, out);
                    else ReportWord.write(context, report, attachments, out);
                }
            }
            for (int i = 0; i < types.size(); i++) {
                String type = types.get(i);
                String filename = base+(PDF.equals(type) ? ".pdf" : ".docx");
                Uri uri = DocumentsContract.createDocument(resolver,folder,type,filename);
                if (uri == null) throw new IOException("Could not create "+filename);
                files.add(uri);
                try (InputStream in = new FileInputStream(staged.get(i));
                     OutputStream out = resolver.openOutputStream(uri,"wt")) {
                    if (out == null) throw new IOException("Cannot write "+filename);
                    ReportWord.copy(in,out);
                }
            }
        } catch (IOException | RuntimeException error) {
            for (Uri uri : files) {
                try { DocumentsContract.deleteDocument(resolver,uri); }
                catch (Exception cleanup) { error.addSuppressed(cleanup); }
            }
            throw error;
        } finally {
            for (File file : staged) file.delete();
        }
    }
}
