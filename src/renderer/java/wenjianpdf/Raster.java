package wenjianpdf;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.function.BiFunction;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;

/** Runs only on the host worker. No PDF objects, scripts, actions or annotations are sent to a reader. */
public final class Raster implements BiFunction<byte[],Integer,byte[]> {
    @Override public byte[] apply(byte[] bytes, Integer page) {
        try (var doc=Loader.loadPDF(bytes)) {
            int count=doc.getNumberOfPages();
            if (doc.isEncrypted() || count<1 || count>512 || page<0 || page>count) throw new IllegalArgumentException();
            if (page==0) return ByteBuffer.allocate(4).putInt(count).array();
            var box=doc.getPage(page-1).getCropBox();
            float side=Math.max(box.getWidth(),box.getHeight());
            if (!Float.isFinite(side) || Math.min(box.getWidth(),box.getHeight())<1 || side>30000)
                throw new IllegalArgumentException();
            var render=new PDFRenderer(doc);
            render.setSubsamplingAllowed(true);
            var image=render.renderImage(page-1, Math.min(6f, 1800f/side), ImageType.RGB);
            var out=new ByteArrayOutputStream();
            try (var dest=new MemoryCacheImageOutputStream(out)) {
                if (!ImageIO.write(image,"png",dest)) throw new IllegalStateException("PNG");
            } finally { image.flush(); }
            return out.toByteArray();
        } catch (java.io.IOException error) { throw new IllegalArgumentException("Cannot read page",error); }
    }
}
