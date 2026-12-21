package wenjian.reader;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * One independent key per page, never a document-wide key. Only ciphertext
 * belongs in the client pack. Use the host's authenticated game connection
 * for grants. No keys in items, NBT, file names, book covers or client saves.
 */
public final class PageSeals {
    private static final int IV=12, TAG=16, KEY=32;
    public static final int TICKET_BYTES=16+KEY;
    private static final int MAX=PageTransfer.PAGE_BYTES+IV+TAG;
    private static final SecureRandom RANDOM=new SecureRandom();
    private PageSeals(){}

    public record Sealed(Grant grant,byte[] blob){}
    public record Grant(UUID id,byte[] key) {
        public Grant {
            if(id==null||key==null||key.length!=KEY)throw new IllegalArgumentException("Invalid page grant");
            key=key.clone();
        }
        @Override public byte[] key(){return key.clone();}
        @Override public String toString(){return "PageGrant[private]";}
        byte[] ticket(){
            return ByteBuffer.allocate(TICKET_BYTES).putLong(id.getMostSignificantBits())
                    .putLong(id.getLeastSignificantBits()).put(key).array();
        }
    }
    public static String filename(UUID id){return id+".wjp";}

    private static byte[] transform(int mode,Grant grant,byte[] iv,byte[] input,int start) throws GeneralSecurityException {
        var cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode,new SecretKeySpec(grant.key,"AES"),new GCMParameterSpec(TAG*8,iv));
        var label=ByteBuffer.allocate(20).putInt(0x574a5001).putLong(grant.id.getMostSignificantBits())
                .putLong(grant.id.getLeastSignificantBits());
        cipher.updateAAD(label.array());
        return cipher.doFinal(input,start,input.length-start);
    }

    public static Sealed seal(byte[] png) throws IOException {
        if(!PageTransfer.withinLimits(png))throw new IOException("Unsupported page");
        try {
            var generator=KeyGenerator.getInstance("AES");
            generator.init(KEY*8,RANDOM);
            Grant g=new Grant(UUID.randomUUID(),generator.generateKey().getEncoded());
            byte[] iv=new byte[IV];RANDOM.nextBytes(iv);
            byte[] result=transform(Cipher.ENCRYPT_MODE,g,iv,png,0);
            return new Sealed(g,ByteBuffer.allocate(IV+result.length).put(iv).put(result).array());
        } catch(GeneralSecurityException ex){throw new IOException("Cannot prepare page",ex);}
    }
    public static byte[] open(Grant grant,byte[] blob) throws IOException {
        if(blob==null||grant==null||blob.length<=IV+TAG||blob.length>MAX)throw new IOException("Invalid page size");
        try {
            var png=transform(Cipher.DECRYPT_MODE,grant,Arrays.copyOf(blob,IV),blob,IV);
            if(!PageTransfer.withinLimits(png))throw new IOException("Invalid page image");
            return png;
        } catch(GeneralSecurityException ex){throw new IOException("Cannot read this edition",ex);}
    }

    /** Only a fixed-length opaque ID can form a path. Never look up a title in the client cache. */
    public static byte[] read(Path clientFolder,byte[] ticket) throws IOException {
        if(ticket==null||ticket.length!=TICKET_BYTES||!Files.isDirectory(clientFolder,LinkOption.NOFOLLOW_LINKS))
            throw new IOException("No cached page");
        var b=ByteBuffer.wrap(ticket);
        var id=new UUID(b.getLong(),b.getLong());
        var file=clientFolder.resolve(filename(id));
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||Files.size(file)>MAX)throw new IOException("No cached page");
        try(var in=Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS)) {
            var blob=in.readNBytes(MAX+1);
            byte[] key=new byte[KEY]; b.get(key);
            var grant=new Grant(id,key);
            Arrays.fill(key,(byte)0);
            try {return open(grant,blob);}finally{Arrays.fill(grant.key,(byte)0);}
        }
    }
}
