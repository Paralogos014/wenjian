package wenjian.reader;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import static wenjian.reader.PageTransfer.*;

/** Standalone JDK 21 check with Art 09 fixtures. No client, server, or live profile required. */
public final class ReaderCheck {
    private static int checks;
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("check "+(checks+1));
        checks++;
    }
    private static boolean near(double a,double b) {return Math.abs(a-b)<1e-7;}

    public static void main(String[] args) throws Exception {
        var previews=Path.of(args[0]);
        if (args.length > 1 && args[1].equals("--fixture")) {
            Files.createDirectories(previews);
            var rng = new java.util.Random(197);
            // PNG transport validation is independent of the optional art export.
            for (int width:new int[]{960,1440}) for (int p=1;p<=4;p++) {
                var im = new java.awt.image.BufferedImage(width, 24, 1);
                for(int x=0;x<width;x++) for(int y=0;y<24;y++) im.setRGB(x,y,rng.nextInt());
                javax.imageio.ImageIO.write(im,"png",previews.resolve(width+"-"+p+".png").toFile());
            }
        }
        var reader=UUID.randomUUID();
        var other=UUID.randomUUID();
        var allowed=new AtomicBoolean(true);
        var receiver=new Receiver();
        try (var sender=new Sender(reader,4,allowed::get)) {
            long seq=0;
            for (int width:new int[]{960,1440}) for (int p=1;p<=4;p++) {
                var job=new Request(sender.session(),++seq,p);
                var data=Files.readAllBytes(previews.resolve(width+"-"+p+".png"));
                check(!sender.request(other,job));
                check(sender.request(reader,job));
                check(!sender.request(reader,job));
                check(sender.rendered(job,data));
                check(sender.next(other)==null);
                receiver.expect(job);
                byte[] result=null;
                for (Chunk chunk; (chunk=sender.next(reader))!=null;) {
                    check(result==null && chunk.bytes().length<=PART_BYTES);
                    result=receiver.receive(chunk);
                }
                check(Arrays.equals(data,result));
                check(!sender.rendered(job,data));
            }
            check(!sender.request(reader,new Request(sender.session(),seq+1,0)));
            check(!sender.request(reader,new Request(sender.session(),seq+1,5)));
            check(!sender.request(reader,new Request(UUID.randomUUID(),seq+1,1)));
            var old=new Request(sender.session(),++seq,1);
            var fresh=new Request(sender.session(),++seq,3);
            var data=Files.readAllBytes(previews.resolve("960-3.png"));
            check(sender.request(reader,old));
            check(sender.request(reader,fresh));
            check(!sender.rendered(old,data));
            check(!sender.rendered(fresh,new byte[32]));
            var bad=data.clone();
            bad[16]=127;
            check(!sender.rendered(fresh,bad));
            check(sender.rendered(fresh,data));
            receiver.expect(fresh);
            check(receiver.receive(new Chunk(old,0,data.length,new byte[20]))==null);
            check(receiver.receive(sender.next(reader))==null);
            allowed.set(false);
            check(sender.next(reader)==null);
            allowed.set(true);
            check(!sender.request(reader,new Request(sender.session(),++seq,2)));
            receiver.close();
            check(receiver.receive(new Chunk(fresh,0,data.length,data))==null);
            receiver.expect(fresh);
            check(receiver.receive(new Chunk(fresh,0,Integer.MAX_VALUE,new byte[12]))==null);
            receiver.expect(fresh);
            check(receiver.receive(new Chunk(fresh,1,20,new byte[19]))==null);
        }
        for (int frame:new int[]{288,640,960,1920}) for(int w:new int[]{720,960,1440}) {
            var window=new PageViewport(frame,frame,w,960,6);
            check(window.width()<=frame+.0001 && window.height()<=frame+.0001);
            double x=frame*.55, y=frame*.47;
            double u=window.paperX(x),v=window.paperY(y);
            window.wheel(x,y,5);
            check(near(window.paperX(x),u) && near(window.paperY(y),v));
            window.drag(-1e6,1e6);
            check(near(window.left()+window.width(),frame) && near(window.top(),0));
            window.resize(frame*2,frame*2);
            check(near(window.left()+window.width(),frame*2));
            window.wheel(0,0,1e6);
            check(window.zoom()==6);
            window.page(720,960);
            check(window.zoom()==1);
            window.fitWidth();
            check(near(window.width(),frame*2) && near(window.top(),0));
        }
        System.out.println("Reader checks passed: "+checks+" (8 PNGs, 12 viewport combinations)");
    }
}
