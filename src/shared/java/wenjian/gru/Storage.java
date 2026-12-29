package wenjian.gru;

import com.google.gson.Gson;
import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.*;
import java.util.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** All network-controlled path segments are UUIDs or bounded integers. */
final class Storage {
    static final Gson JSON=new Gson();
    static Path directory(Path dir)throws IOException{
        dir=dir.toAbsolutePath().normalize();
        Path path=dir.getRoot();
        for(Path part:dir){
            path=path.resolve(part);
            if(Files.notExists(path,NOFOLLOW_LINKS))Files.createDirectory(path);
            var a=Files.readAttributes(path,BasicFileAttributes.class,NOFOLLOW_LINKS);
            if(!a.isDirectory()||a.isOther()||a.isSymbolicLink())throw new IOException("unsafe directory");
        }
        return dir;
    }
    static byte[] read(Path p,int max)throws IOException{
        if(!Files.isRegularFile(p,NOFOLLOW_LINKS)||Files.size(p)>max)throw new IOException("invalid file");
        try(var in=Files.newInputStream(p,NOFOLLOW_LINKS)){
            byte[] result=in.readNBytes(max+1);
            if(result.length>max)throw new IOException("file too large");
            return result;
        }
    }
    static void write(Path p,byte[] data)throws IOException{
        Path temp=Files.createTempFile(directory(p.getParent()),".incoming-",".part");
        try{
            Files.write(temp,data,StandardOpenOption.TRUNCATE_EXISTING,NOFOLLOW_LINKS);
            Files.move(temp,p,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        }finally{Files.deleteIfExists(temp);}
    }
    static void save(Path p,Object o)throws IOException{write(p,JSON.toJson(o).getBytes(java.nio.charset.StandardCharsets.UTF_8));}
    static <T> T load(Path p,Class<T> type)throws IOException{
        try{return Objects.requireNonNull(JSON.fromJson(new String(read(p,8*1024*1024),java.nio.charset.StandardCharsets.UTF_8),type));}
        catch(RuntimeException e){throw new IOException("invalid data",e);}
    }
    static String sha(byte[] data){
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));}
        catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    private Storage(){}
}
