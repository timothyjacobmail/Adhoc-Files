package com.adhocsafety.sitereport;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import org.json.*;
import static java.nio.charset.StandardCharsets.UTF_8;

// Populate the fixed Word form and expand variable-length sections in place.
// Generate native Word tables so rows can reflow when edited.
final class ReportWord {
    private static final String OFFICE = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private final StringBuilder body = new StringBuilder(), links = new StringBuilder();
    private static final java.util.regex.Pattern SLOT = java.util.regex.Pattern.compile("\\{\\{([^{}]+)\\}\\}");
    private final ZipOutputStream zip;
    private final JSONObject data;
    private final File attachments;
    private boolean firstPhoto = true;
    private int imageId = 10, photoStart;
    private int[] grid;

    private ReportWord(ZipOutputStream zip, JSONObject data, File attachments) {
        this.zip = zip;
        this.data = data;
        this.attachments = attachments;
    }

    static void write(Context context, JSONObject data, File attachments, OutputStream out) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            new ReportWord(zip, data, attachments).generate(context);
        }
    }

    private static String escape(String s) {
        return s.replaceAll("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\uFFFE\\uFFFF]", "")
                .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private void part(String path, String xml) throws IOException {
        zip.putNextEntry(new ZipEntry(path));
        zip.write(xml.getBytes(UTF_8));
        zip.closeEntry();
    }

    private static String link(String id, String type, String path) {
        return "<Relationship Id='" + id + "' Type='" + OFFICE + "/" + type + "' Target='" + path + "'/>";
    }

    private void generate(Context context) throws IOException {
        String phone = context.getSharedPreferences("export", 0).getString("emergency", "");
        String form = null, relationships = null;
        try (ZipInputStream layout = new ZipInputStream(context.getAssets().open("site-report.docx"))) {
            for (ZipEntry e; (e = layout.getNextEntry()) != null;) {
                String path = e.getName();
                if (path.equals("word/document.xml")) form = readXml(layout);
                else if (path.equals("word/_rels/document.xml.rels")) relationships = readXml(layout);
                else if (path.equals("word/header1.xml") || path.equals("word/header2.xml")) part(path,readXml(layout).replace("{{phone}}",phone.isEmpty() ? "" : "EMERGENCY CONTACT: " + escape(phone)));
                else {
                    zip.putNextEntry(new ZipEntry(path));
                    copy(layout,zip);
                    zip.closeEntry();
                }
            }
        }
        if (form == null || relationships == null) throw new IOException("Incomplete Word template");
        // Replace whole placeholder paragraphs with table and image blocks.
        for (String marker : new String[]{"{{entries}}","{{images}}"}) {
            int at = form.indexOf(marker);
            if (at < 0) throw new IOException("Missing Word block "+marker);
            form = form.substring(0,form.lastIndexOf("<w:p>",at)) + marker + form.substring(form.indexOf("</w:p>",at)+6);
        }
        java.util.regex.Matcher matcher = SLOT.matcher(form);
        int end = 0;
        while (matcher.find()) {
            body.append(form,end,matcher.start());
            String field = matcher.group(1);
            if (field.equals("entries")) entries();
            else if (field.equals("images")) images();
            else body.append(escape(fieldText(field)).replace("\r","").replace("\n","</w:t><w:br/><w:t xml:space='preserve'>"));
            end = matcher.end();
        }
        String tail = form.substring(end);
        if (ReportData.array(data,"photos").length() > 0) {
            int from = tail.indexOf("<w:sectPr>");
            String section = tail.substring(from,tail.indexOf("</w:sectPr>")+11);
            if (body.substring(0,photoStart).endsWith("</w:p>"))
                body.insert(body.lastIndexOf("</w:pPr>",photoStart),section);
            else
                body.insert(photoStart,"<w:p><w:pPr><w:spacing w:before='0' w:after='0'/>"+section+"</w:pPr></w:p>");
            tail = tail.replace("r:id=\"header\"","r:id=\"photos\"");
        }
        body.append(tail);
        part("word/document.xml", body.toString());
        part("word/_rels/document.xml.rels",relationships.replace("</Relationships>", links + "</Relationships>"));
    }

    private static String readXml(InputStream stream) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        copy(stream,bytes);
        return bytes.toString("UTF-8");
    }

    private String fieldText(String key) {
        switch (key) {
            case "break": return "\n";
            case "technician": return person(ReportData.TECH_FIELDS);
            case "engineer": return person(ReportData.ENG_FIELDS);
            case "client": return person(ReportData.CLIENT_FIELDS);
        }
        if (key.matches("[0-9]+:[0-9]+"))
            return ReportData.object(data,"checks").optBoolean(key) ? "☑" : "☐";
        return ReportData.detailEnabled(data,key) ? value(key) : "";
    }

    static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[32768];
        for (int n; (n = in.read(buffer)) != -1;) out.write(buffer, 0, n);
    }

    private void paragraph(String text, boolean bold, boolean title) {
        body.append("<w:p><w:pPr>");
        if (title) body.append("<w:keepNext/>");
        body.append("<w:spacing w:before='0' w:after='0' w:line='210' w:lineRule='auto'/>");
        if (title) body.append("<w:jc w:val='center'/>");
        body.append("</w:pPr><w:r><w:rPr><w:rFonts w:ascii='Arial' w:hAnsi='Arial'/>");
        if (bold) body.append("<w:b/>");
        body.append("<w:sz w:val='").append(title || grid.length == 1 ? 22 : 18).append("'/></w:rPr><w:t xml:space='preserve'>")
            .append(escape(text).replace("\r","").replace("\n","</w:t><w:br/><w:t xml:space='preserve'>"))
            .append("</w:t></w:r></w:p>");
    }

    private void table(int... widths) {
        grid = widths;
        body.append("<w:tbl><w:tblPr><w:tblW w:w='10300' w:type='dxa'/><w:tblBorders>");
        for (String edge : new String[]{"top","left","bottom","right","insideH","insideV"})
            body.append("<w:").append(edge).append(" w:val='single' w:sz='4' w:color='000000'/>");
        body.append("</w:tblBorders><w:tblLayout w:type='fixed'/><w:tblCellMar><w:left w:w='60' w:type='dxa'/><w:right w:w='60' w:type='dxa'/></w:tblCellMar></w:tblPr><w:tblGrid>");
        for (int width : widths) body.append("<w:gridCol w:w='").append(width * 20).append("'/>");
        body.append("</w:tblGrid>");
    }

    private void row(boolean header, String... values) {
        body.append("<w:tr>");
        body.append("<w:trPr><w:trHeight w:val='").append(grid.length==1 ? 340 : 300).append("'/>");
        if (header) body.append("<w:tblHeader/>");
        body.append("</w:trPr>");
        for (int i = 0; i < values.length; i++) {
            body.append("<w:tc><w:tcPr><w:tcW w:w='").append(grid[i]*20).append("' w:type='dxa'/>");
            if (header) body.append("<w:shd w:fill='D0CECE'/>");
            body.append("<w:vAlign w:val='center'/></w:tcPr>");
            paragraph(values[i], header, false);
            body.append("</w:tc>");
        }
        body.append("</w:tr>");
    }

    private String value(String key) { return ReportData.text(data, key); }

    private void entries() {
        table(515);
        JSONArray comments = ReportData.array(data,"comments");
        for (int i=0; i<(comments.length()==0 ? 5 : comments.length()); i++) row(false,comments.optString(i));
        body.append("</w:tbl>");
        for (String section : ReportData.MATERIAL_SECTIONS) materials(section);
        gap();
    }

    private void gap() {
        body.append("<w:p><w:pPr><w:keepNext/><w:spacing w:before='0' w:after='0' w:line='40' w:lineRule='exact'/></w:pPr></w:p>");
    }

    private void band(String section) {
        body.append("<w:tr><w:trPr><w:trHeight w:val='400'/><w:tblHeader/></w:trPr>"
                + "<w:tc><w:tcPr><w:tcW w:w='10300' w:type='dxa'/><w:gridSpan w:val='")
            .append(grid.length).append("'/><w:shd w:fill='D9E2F3'/><w:vAlign w:val='center'/></w:tcPr>");
        paragraph("Material " + Character.toUpperCase(section.charAt(9)) + section.substring(10),true,true);
        body.append("</w:tc></w:tr>");
    }

    private String person(String[] keys) {
        return "Name: " + value(keys[0]) + "\nMob: " + value(keys[1]) + "\nDate: " + value(keys[2]);
    }

    private void materials(String section) {
        JSONArray items = ReportData.array(data,section);
        boolean existing = section.equals("Material existing"), replaced = section.equals("Material replaced");
        String[] keys = replaced ? new String[]{"description","quantity","Observation","Reason for damage","remark"}
                                 : new String[]{"description","quantity","remark"};
        int height = existing ? Math.max(5,(items.length()+1)/2) : items.length();
        int printed = 0;
        for (int i = 0; i < height; i++) {
            String[] fields = new String[existing ? 8 : keys.length+1];
            boolean filled = false;
            for (int side = 0; side < (existing ? 2 : 1); side++) {
                int index = i + side*height, offset = side*4;
                JSONObject item = items.optJSONObject(index);
                fields[offset] = Integer.toString((existing ? index : printed)+1);
                for (int j = 0; j < keys.length; j++) {
                    String v = item == null ? "" : ReportData.text(item,keys[j]);
                    filled |= !v.isEmpty();
                    fields[offset+j+1] = j == 1 && v.matches("[0-9]") ? "0"+v : v;
                }
            }
            if (!existing && !filled) continue;
            if (printed++ == 0) {
                gap();
                if (existing) {
                    table(40,111,35,71,40,111,35,72);
                    band(section);
                    row(true,"Sl. No","Description","Qty","Remark","Sl. No","Description","Qty","Remark");
                } else if (replaced) {
                    table(42,122,40,105,116,90);
                    band(section);
                    row(true,"Sl. No","Description","Qty","Observation","Reason for damage","Remark");
                } else {
                    table(42,233,50,190);
                    band(section);
                    row(true,"Sl. No","Description","Qty","Remark");
                }
            }
            row(false,fields);
        }
        if (printed > 0) body.append("</w:tbl>");
    }

    private void images() throws IOException {
        if (!value("signature").isEmpty()) {
            Bitmap ink = SignaturePlacement.ink(new File(attachments,value("signature")));
            try {
                SignaturePlacement pos = SignaturePlacement.read(data);
                float aspect = (float) ink.getHeight()/ink.getWidth();
                if (pos != null) pos = pos.fit(595,842,aspect);
                float width = pos == null ? Math.min(132,43/aspect) : pos.width;
                int start = body.length();
                picture("png",width,width*aspect,pos,false);
                if (pos != null && pos.page == 0) {
                    String anchor = body.substring(start);
                    body.setLength(start);
                    body.insert(body.indexOf("</w:p>"),anchor.substring(anchor.indexOf("<w:r>"),anchor.lastIndexOf("</w:p>")));
                }
                if (!ink.compress(Bitmap.CompressFormat.PNG,100,zip)) throw new IOException("Signature encoding failed");
                zip.closeEntry();
            } finally { ink.recycle(); }
        }
        photoStart = body.length();
        JSONArray photos = ReportData.array(data,"photos");
        for (int i=0; i<photos.length(); i++) {
            File file = new File(attachments,photos.optString(i));
            BitmapFactory.Options size = new BitmapFactory.Options();
            size.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getPath(),size);
            if (size.outWidth <= 0 || size.outHeight <= 0) throw new IOException("Cannot read photo " + (i+1));
            float scale = Math.min(515f/size.outWidth,641f/size.outHeight);
            picture("jpg",size.outWidth*scale,size.outHeight*scale,null,true);
            firstPhoto = false;
            try (InputStream in = new FileInputStream(file)) { copy(in,zip); }
            zip.closeEntry();
        }
    }

    private void picture(String ext,float width,float height,SignaturePlacement pos,boolean photo) throws IOException {
        String id = "img"+(++imageId), path = "media/"+id+"."+ext;
        links.append(link(id,"image",path));
        String dims = " cx='"+Math.round(width*12700)+"' cy='"+Math.round(height*12700)+"'/>";
        body.append("<w:p><w:pPr>");
        if (photo && !firstPhoto) body.append("<w:pageBreakBefore/>");
        body.append("<w:spacing w:before='").append(photo ? Math.round((23+(641-height)/2)*20) : 220)
            .append(photo ? "' w:after='0'/>" : "' w:after='140' w:line='920' w:lineRule='atLeast'/>");
        if (!photo) body.append("<w:ind w:right='").append(Math.max(0,Math.round((173-width)*10))).append("'/>");
        body.append("<w:jc w:val='")
            .append(photo ? "center" : "right").append("'/></w:pPr><w:r><w:drawing>");
        if (pos == null) body.append("<wp:inline>");
        else body.append("<wp:anchor simplePos='0' relativeHeight='100' behindDoc='0' locked='0' layoutInCell='0' allowOverlap='1'>"
                + "<wp:simplePos x='0' y='0'/><wp:positionH relativeFrom='page'><wp:posOffset>")
                .append(Math.round(pos.x*12700)).append("</wp:posOffset></wp:positionH><wp:positionV relativeFrom='page'><wp:posOffset>")
                .append(Math.round(pos.y*12700)).append("</wp:posOffset></wp:positionV>");
        body.append("<wp:extent").append(dims);
        if (pos != null) body.append("<wp:wrapNone/>");
        body.append("<wp:docPr id='").append(imageId).append("' name='").append(id)
            .append("'/><a:graphic><a:graphicData uri='http://schemas.openxmlformats.org/drawingml/2006/picture'>"
                + "<pic:pic><pic:nvPicPr><pic:cNvPr id='0' name='").append(id)
            .append("'/><pic:cNvPicPr/></pic:nvPicPr><pic:blipFill><a:blip r:embed='").append(id)
            .append("'/><a:stretch><a:fillRect/></a:stretch></pic:blipFill><pic:spPr><a:xfrm><a:off x='0' y='0'/><a:ext")
            .append(dims).append("</a:xfrm><a:prstGeom prst='rect'><a:avLst/></a:prstGeom></pic:spPr>"
                + "</pic:pic></a:graphicData></a:graphic>")
            .append(pos == null ? "</wp:inline>" : "</wp:anchor>").append("</w:drawing></w:r></w:p>");
        zip.putNextEntry(new ZipEntry("word/"+path));
    }
}
