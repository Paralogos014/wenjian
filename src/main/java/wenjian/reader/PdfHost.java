package wenjian.reader;

import java.io.*;
import java.nio.file.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.function.BiFunction;

/** Isolated host-only implementation. Only library binaries ever reach the temp directory.
 * The platform parent avoids package collisions with mods using other versions of PDFBox. */
public final class PdfHost implements AutoCloseable {
    private final List<Path> jars = new ArrayList<>();
    private Path directory;
    private URLClassLoader loader;
    private BiFunction<byte[],Integer,byte[]> renderer;

    @SuppressWarnings("unchecked")
    private void init() throws IOException {
        if (renderer!=null) return;
        try {
            directory=Files.createTempDirectory("wenjian-libs-");
            List<URL> urls=new ArrayList<>();
            for (String name: List.of("renderer","pdfbox-3.0.8","fontbox-3.0.8","pdfbox-io-3.0.8","commons-logging-1.4.0")) {
                Path dest=directory.resolve(name+".jar");
                jars.add(dest);
                try (var in=PdfHost.class.getResourceAsStream("/wenjian/embedded/"+name+".bin")) {
                    if (in==null) throw new IOException("Missing embedded library "+name);
                    Files.copy(in,dest);
                }
                urls.add(dest.toUri().toURL());
            }
            loader=new URLClassLoader(urls.toArray(URL[]::new),ClassLoader.getPlatformClassLoader());
            renderer=(BiFunction<byte[],Integer,byte[]>)loader.loadClass("wenjianpdf.Raster").getConstructor().newInstance();
        } catch (ReflectiveOperationException|IOException|LinkageError ex) { close(); throw new IOException(ex); }
    }

    public int count(byte[] pdf) throws IOException {return ByteBuffer.wrap(render(pdf,0)).getInt();}
    public synchronized byte[] render(byte[] pdf,int page) throws IOException {
        init();
        Thread t=Thread.currentThread();
        var old=t.getContextClassLoader();
        try {
            t.setContextClassLoader(loader);
            return renderer.apply(pdf,page);
        } finally {t.setContextClassLoader(old);}
    }

    @Override public synchronized void close() throws IOException {
        renderer=null;
        if (loader!=null) loader.close();
        loader=null;
        for (var file:jars) Files.deleteIfExists(file);
        jars.clear();
        if (directory!=null) Files.deleteIfExists(directory);
        directory=null;
    }
}
