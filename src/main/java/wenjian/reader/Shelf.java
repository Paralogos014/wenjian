package wenjian.reader;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Host-provided material only. Input titles are matched against entries, never used as paths. */
public final class Shelf implements AutoCloseable {
    public static final int MAX_BYTES=32*1024*1024;
    private static final int CACHE=24*1024*1024;
    private final PdfHost pdf=new PdfHost();
    private final Path root;
    private final Map<String,Cached> images=new LinkedHashMap<>(16,.75f,true);
    private int bytes;
    // Worker-confined. Remember only file metadata, not source bytes or page keys.
    private final Map<Ref,Stamp> editions=new LinkedHashMap<>(32,.75f,true){
        @Override protected boolean removeEldestEntry(Map.Entry<Ref,Stamp> e){return size()>128;}
    };
    private record Stamp(Path path,Object key,long size,java.nio.file.attribute.FileTime modified) {}
    private record Cached(Stamp stamp,byte[] png) {}
    private static Stamp stamp(Path path) throws IOException {
        var a=Files.readAttributes(path,java.nio.file.attribute.BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
        if(!a.isRegularFile()||a.size()<1||a.size()>MAX_BYTES)throw new IOException();
        return new Stamp(path,a.fileKey(),a.size(),a.lastModifiedTime());
    }
    public record Ref(String file, String digest, int pages) {}
    public record Page(String text, byte[] picture) {}
    private record Source(String name,byte[] bytes,String digest,Stamp stamp) {}

    public Shelf(Path root) { this.root=root; }
    public void prepare() throws IOException {
        if (Files.isSymbolicLink(root)) throw new IOException();
        Files.createDirectories(root);
    }

    public static boolean safe(String title) {
        return !title.isBlank() && title.length()<=160 && !title.startsWith(".")
                && title.chars().noneMatch(c->c=='/' || c=='\\' || c==':' || Character.isISOControl(c));
    }

    private Source file(String title) throws Exception {
        if (!safe(title)||Files.isSymbolicLink(root)) throw new IOException();
        Path match=null;
        try (var entries=Files.newDirectoryStream(root)) {
            for (Path p:entries) {
                String name=p.getFileName().toString();
                var lower=name.toLowerCase(Locale.ROOT);
                if (!safe(name)||(!lower.endsWith(".pdf")&&!lower.endsWith(".txt"))) continue;
                if (!(title.equals(name)||title.equals(name.substring(0,name.length()-4)))) continue;
                if (!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)) continue;
                if (match!=null) throw new IOException("Ambiguous title");
                match=p;
            }
        }
        if (match==null || Files.size(match)>MAX_BYTES) throw new FileNotFoundException();
        var meta=stamp(match);
        try (var in=Files.newInputStream(match,LinkOption.NOFOLLOW_LINKS)) {
            byte[] data=in.readNBytes(MAX_BYTES+1);
            if (data.length!=meta.size||!meta.equals(stamp(match))) throw new IOException();
            return new Source(match.getFileName().toString(),data,
                    HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data)),meta);
        }
    }

    // Predictable line breaks in notices. An explicit form feed starts a fresh page.
    public static List<String> split(byte[] data) throws IOException {
        if (data.length>524288) throw new IOException();
        String text=StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(data)).toString()
                .replace("\r\n","\n").replace('\r','\n').replace("\t","    ").replace("\ufeff","");
        var pages=new ArrayList<String>();
        var page=new StringBuilder();
        int columns=0,lines=1;
        for (int i=0; i<text.length();) {
            int c=text.codePointAt(i);
            i+=Character.charCount(c);
            if (c=='\f') { pages.add(page.toString());page.setLength(0);columns=0;lines=1; }
            else if (c=='\n' || !Character.isISOControl(c)) {
                if (c=='\n'||columns>=30) {
                    columns=0;
                    if (++lines>18) {pages.add(page.toString());page.setLength(0);lines=1;}
                    else page.append('\n');
                }
                if (c!='\n') {page.appendCodePoint(c);columns++;}
            }
            if (pages.size()>=512) throw new IOException();
        }
        if (!page.isEmpty()||pages.isEmpty()) pages.add(page.toString());
        return List.copyOf(pages);
    }

    private static boolean text(String name){return name.toLowerCase(Locale.ROOT).endsWith(".txt");}
    public Ref inspect(String name) throws Exception {
        Source f=file(name);
        int count=text(f.name)?split(f.bytes).size():pdf.count(f.bytes);
        var ref=new Ref(f.name,f.digest,count);
        editions.put(ref,f.stamp);
        return ref;
    }

    /** No rasterization on the pre-distributed path. Removal and replacement still revoke
     * new page requests. A cold start verifies the actual bytes before using the index. */
    public void confirm(Ref ref) throws IOException {
        if(ref==null||!safe(ref.file)||Files.isSymbolicLink(root))throw new IOException("Invalid host document");
        var known=editions.get(ref);
        if(known!=null&&known.equals(stamp(known.path)))return;
        try {
            var current=file(ref.file);
            if(!ref.file.equals(current.name)||!ref.digest.equals(current.digest))throw new IOException("Edition changed");
            editions.put(ref,current.stamp);
        } catch(IOException ex) {throw ex;}
          catch(Exception ex) {throw new IOException("Cannot verify edition",ex);}
    }

    public Page page(Ref ref,int number) throws Exception {
        if (number<1||number>ref.pages) throw new IOException();
        // Only return a previously validated edition. A missing, replaced or modified
        // source invalidates the fast path. The full digest is checked on every miss.
        String key=ref.digest+"/"+number;
        var hit=images.get(key);
        if(hit!=null&&!Files.isSymbolicLink(root)&&hit.stamp.path.getFileName().toString().equals(ref.file)
                &&hit.stamp.equals(stamp(hit.stamp.path)))return new Page("",hit.png);
        Source f=file(ref.file);
        if (!ref.digest.equals(f.digest)||!ref.file.equals(f.name)) throw new IOException("Edition changed");
        if (text(f.name)) return new Page(split(f.bytes).get(number-1),null);
        var image=hit==null?null:hit.png;
        if (image==null) {
            image=pdf.render(f.bytes,number);
            if (!PageTransfer.withinLimits(image)) throw new IOException("Unsupported page");
            while(bytes+image.length>CACHE) {
                var old=images.keySet().iterator().next();
                bytes-=images.remove(old).png.length;
            }
            bytes+=image.length;
        }
        images.put(key,new Cached(f.stamp,image));
        return new Page("",image);
    }
    @Override public void close() throws IOException {images.clear();editions.clear();pdf.close();}
}
