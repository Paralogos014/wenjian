package wenjian.reader;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/**
 * Offline distribution. Publish only client/; server/index.wji contains private
 * edition names and page grants. Source PDFs stay on the host and remain authoritative.
 */
public final class EventPack {
    private static final int MAGIC=0x574a4931; // WJI1
    private static final String INDEX="index.wji";
    private static final int MAX_DOCUMENTS=4096, MAX_PAGES=32768, MAX_INDEX=4*1024*1024;
    private final Map<Shelf.Ref,List<PageSeals.Grant>> documents;
    private final int size;

    private EventPack(Map<Shelf.Ref,List<PageSeals.Grant>> documents,int size){
        this.documents=Map.copyOf(documents);
        this.size=size;
    }
    public int size(){return size;}

    /** The live, host-validated edition must match in all three fields. Pages are one-based. */
    public PageSeals.Grant lookup(Shelf.Ref doc,int page){
        if(doc==null||page<1||page>doc.pages())return null;
        var pages=documents.get(doc);
        if(pages==null)return null;
        // Grant makes defensive copies when accepting or exposing key bytes.
        return pages.get(page-1);
    }

    private static void require(boolean ok) throws IOException {
        if(!ok)throw new IOException("Invalid event pack");
    }
    private static MessageDigest digest(){
        try{return MessageDigest.getInstance("SHA-256");}
        catch(NoSuchAlgorithmException ex){throw new IllegalStateException(ex);}
    }

    /** Reject links in parent components too, including non-directory reparse points. */
    private static Path directory(Path input) throws IOException {
        // Inspect links before resolving "..". Normalizing first could mask a
        // link in an intermediate component of the caller's path.
        var path=input.toAbsolutePath();
        Path cursor=path.getRoot();
        for(Path part:path){
            cursor=cursor.resolve(part);
            var a=Files.readAttributes(cursor,BasicFileAttributes.class,NOFOLLOW_LINKS);
            require(a.isDirectory()&&!a.isSymbolicLink()&&!a.isOther());
        }
        return path.toRealPath();
    }
    private static boolean pdf(String name){
        return name.toLowerCase(Locale.ROOT).endsWith(".pdf");
    }
    private static List<String> sources(Path root) throws IOException {
        var names=new ArrayList<String>();
        try(var entries=Files.newDirectoryStream(root)){
            for(Path p:entries){
                var a=Files.readAttributes(p,BasicFileAttributes.class,NOFOLLOW_LINKS);
                require(!a.isSymbolicLink()&&!a.isOther());
                String name=p.getFileName().toString();
                if(!pdf(name))continue;
                require(names.size()<MAX_DOCUMENTS&&a.isRegularFile()&&a.size()>0
                        &&a.size()<=Shelf.MAX_BYTES&&Shelf.safe(name));
                names.add(name);
            }
        }
        require(!names.isEmpty());
        names.sort(String::compareTo);
        return names;
    }

    /** WJI1, document count, then UTF filename, 32-byte source digest, page count
     * and repeated UUID + 32-byte key. The trailing checksum detects storage errors.
     * The private directory itself must be trusted and never served to clients.
     */
    public static EventPack load(Path privateFolder) throws IOException {
        Path file=directory(privateFolder).resolve(INDEX);
        var attr=Files.readAttributes(file,BasicFileAttributes.class,NOFOLLOW_LINKS);
        require(attr.isRegularFile()&&!attr.isOther()&&attr.size()>40&&attr.size()<=MAX_INDEX);
        byte[] data;
        try(var input=Files.newInputStream(file,NOFOLLOW_LINKS)){
            data=input.readNBytes((int)attr.size()+1);
        }
        require(data.length==attr.size());
        int body=data.length-32;
        var hash=digest();
        hash.update(data,0,body);
        require(MessageDigest.isEqual(hash.digest(),Arrays.copyOfRange(data,body,data.length)));
        var documents=new LinkedHashMap<Shelf.Ref,List<PageSeals.Grant>>();
        var ids=new HashSet<UUID>();
        var names=new HashSet<String>();
        try(var in=new DataInputStream(new ByteArrayInputStream(data,0,body))){
            require(in.readInt()==MAGIC);
            int count=in.readInt();
            require(count>0&&count<=MAX_DOCUMENTS);
            for(int i=0;i<count;i++){
                String name=in.readUTF();
                require(Shelf.safe(name)&&pdf(name)&&names.add(name));
                byte[] fingerprint=new byte[32];
                in.readFully(fingerprint);
                int pages=in.readInt();
                require(pages>=1&&pages<=512&&pages<=MAX_PAGES-ids.size());
                var ref=new Shelf.Ref(name,HexFormat.of().formatHex(fingerprint),pages);
                var grants=new ArrayList<PageSeals.Grant>(pages);
                for(int page=1;page<=pages;page++){
                    UUID id=new UUID(in.readLong(),in.readLong());
                    require(ids.add(id));
                    byte[] key=new byte[32];
                    in.readFully(key);
                    grants.add(new PageSeals.Grant(id,key));
                }
                documents.put(ref,List.copyOf(grants));
            }
            require(in.read()==-1);
        }catch(IllegalArgumentException bad){
            throw new IOException("Invalid page entry");
        }
        return new EventPack(documents,ids.size());
    }

    private static void writeIndex(Path path,Map<Shelf.Ref,List<PageSeals.Grant>> documents) throws IOException {
        var bytes=new ByteArrayOutputStream();
        try(var out=new DataOutputStream(bytes)){
            out.writeInt(MAGIC);
            out.writeInt(documents.size());
            for(var row:documents.entrySet()){
                Shelf.Ref ref=row.getKey();
                out.writeUTF(ref.file());
                out.write(HexFormat.of().parseHex(ref.digest()));
                out.writeInt(ref.pages());
                for(var grant:row.getValue()){
                    out.writeLong(grant.id().getMostSignificantBits());
                    out.writeLong(grant.id().getLeastSignificantBits());
                    out.write(grant.key());
                }
            }
        }
        byte[] body=bytes.toByteArray();
        require(body.length+32<=MAX_INDEX);
        try(var output=Files.newOutputStream(path,StandardOpenOption.CREATE_NEW)){
            output.write(body);
            output.write(digest().digest(body));
        }
    }

    private static EventPack produce(Path root,Path staging) throws Exception {
        var files=sources(root);
        Path client=Files.createDirectory(staging.resolve("client"));
        Path server=Files.createDirectory(staging.resolve("server"));
        var documents=new LinkedHashMap<Shelf.Ref,List<PageSeals.Grant>>();
        int total=0;
        try(var shelf=new Shelf(root)){
            for(String name:files){
                Shelf.Ref ref=shelf.inspect(name);
                require(ref.file().equals(name)&&ref.pages()>0&&ref.pages()<=512
                        &&ref.pages()<=MAX_PAGES-total);
                var grants=new ArrayList<PageSeals.Grant>(ref.pages());
                for(int n=1;n<=ref.pages();n++){
                    byte[] png=shelf.page(ref,n).picture();
                    require(PageTransfer.withinLimits(png));
                    var sealed=PageSeals.seal(png);
                    var grant=sealed.grant();
                    Path dest=client.resolve(PageSeals.filename(grant.id()));
                    Files.write(dest,sealed.blob(),StandardOpenOption.CREATE_NEW);
                    // Re-read the staged bytes, not a second copy of the supplied blob.
                    require(Arrays.equals(png,PageSeals.read(client,grant.ticket())));
                    grants.add(grant);
                }
                documents.put(ref,grants);
                total+=ref.pages();
            }
            // A long export may race changes to earlier documents or the folder.
            require(files.equals(sources(root)));
            for(var ref:documents.keySet())require(ref.equals(shelf.inspect(ref.file())));
        }
        writeIndex(server.resolve(INDEX),documents);
        EventPack result=load(server);
        require(result.size()==total);
        for(var row:documents.entrySet()){
            for(int n=1;n<=row.getValue().size();n++){
                var grant=row.getValue().get(n-1);
                var loaded=result.lookup(row.getKey(),n);
                require(loaded!=null&&loaded.id().equals(grant.id())&&Arrays.equals(loaded.key(),grant.key()));
            }
        }
        return result;
    }

    private static void absent(Path dest) throws IOException {
        try{Files.readAttributes(dest,BasicFileAttributes.class,NOFOLLOW_LINKS);}
        catch(NoSuchFileException absent){return;}
        throw new FileAlreadyExistsException("Choose a new output directory");
    }

    // Clean up only the fresh private staging directory. Never follow links or
    // traverse the host's input, the requested destination, or another build.
    private static void discard(Path staging) throws IOException {
        if(!directory(staging).equals(staging))throw new IOException("Unexpected staging directory");
        for(String child:List.of("server","client")){
            Path sub=staging.resolve(child);
            if(Files.notExists(sub,NOFOLLOW_LINKS))continue;
            require(directory(sub).equals(sub));
            try(var files=Files.newDirectoryStream(sub)){
                for(Path file:files){
                    String name=file.getFileName().toString();
                    require(child.equals("server")?name.equals(INDEX):name.matches("[0-9a-f-]{36}\\.wjp"));
                    Files.delete(file);
                }
            }
            Files.delete(sub);
        }
        Files.delete(staging);
    }

    /** Build into a fresh sibling. A file system without atomic directory moves
     * must fail rather than make a partly copied release visible. */
    public static EventPack build(Path source,Path output) throws IOException {
        Path root=directory(source);
        Path target=output.toAbsolutePath();
        require(target.getParent()!=null&&!target.getFileName().toString().equals(".")
                &&!target.getFileName().toString().equals(".."));
        Path parent=directory(target.getParent());
        require(!parent.startsWith(root));
        Path dest=parent.resolve(target.getFileName());
        absent(dest);
        Path staging=Files.createTempDirectory(parent,".wenjian-incomplete-");
        boolean published=false;
        try{
            EventPack result=produce(root,staging);
            absent(dest);
            Files.move(staging,dest,StandardCopyOption.ATOMIC_MOVE);
            published=true;
            return result;
        }catch(Exception|LinkageError problem){
            throw new IOException("Cannot prepare event pack",problem);
        }finally{
            if(!published)discard(staging);
        }
    }

    public static void main(String[] args){
        if(args.length!=2){
            System.err.println("用法  java -cp wenjian.jar wenjian.reader.EventPack <原件目录> <全新输出目录>");
            System.exit(2);
            return;
        }
        try{
            var pack=build(Path.of(args[0]),Path.of(args[1]));
            System.out.printf("完成 %d 页。仅分发 client/，请保密保存 server/ 和原件。%n",pack.size());
        }catch(Exception|LinkageError problem){
            // Use a separate preflight for local document diagnostics. Build logs
            // must be safe to share without divulging titles, paths or grants.
            System.err.println("制作失败。请预检 PDF，确认输出位于原件目录外、父目录已存在且输出目录尚不存在。");
            System.exit(1);
        }
    }
}
