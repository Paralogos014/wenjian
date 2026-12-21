package wenjian.reader;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** Local author check using the shipped reader. No game, live world or file conversion software needed. */
public final class Preflight {
    private Preflight(){}
    public static void main(String[] args) throws IOException {
        if(args.length!=1){
            System.err.println("用法  java -cp wenjian-0.3.0.jar wenjian.reader.Preflight <待检查的文稿目录>");
            System.exit(2);
        }
        if(!check(Path.of(args[0])))System.exit(1);
    }
    static boolean check(Path folder) throws IOException {
        if(!Files.isDirectory(folder,LinkOption.NOFOLLOW_LINKS))throw new IOException("请选择本机文稿目录");
        List<String> names;
        try (var files=Files.list(folder)) {
            names=files.filter(p->Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS))
                    .map(p->p.getFileName().toString()).filter(n->n.toLowerCase(Locale.ROOT).matches(".+\\.(pdf|txt)"))
                    .sorted().toList();
        }
        int good=0,total=0;
        try(var shelf=new Shelf(folder)){
            for(String name:names) {
                int n=0;
                try {
                    Shelf.Ref doc=shelf.inspect(name);
                    long bytes=0;
                    int largest=0;
                    for(n=1;n<=doc.pages();n++){
                        var page=shelf.page(doc,n);
                        int size=page.picture()==null?page.text().getBytes(java.nio.charset.StandardCharsets.UTF_8).length:page.picture().length;
                        bytes+=size;
                        largest=Math.max(largest,size);
                    }
                    good++;total+=doc.pages();
                    var title=name.substring(0,name.length()-4);
                    long same=names.stream().filter(x->x.substring(0,x.length()-4).equals(title)).count();
                    System.out.printf("通过  %s  %d 页  共 %d B  最大页 %d B%s%s%n",name,doc.pages(),bytes,largest,
                            same>1?"  同名，请连扩展名一起绑定":"",
                            largest>512*1024?"  大图，建议分拆或压缩后再试":"");
                } catch(Exception|LinkageError ex) {
                    System.err.printf("检查失败  %s  %s  请检查命名、格式、大小、字体和加密设置%n",name,n==0?"打开文档":"第 "+n+" 页");
                }
            }
        }
        System.out.printf("可用 %d / %d 份  共 %d 页%n",good,names.size(),total);
        return good>0&&good==names.size();
    }
}
