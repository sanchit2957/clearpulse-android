import in.clearpulse.cleaner.JunkEngine;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

public class JunkEngineTest {
    static final long NOW=Instant.parse("2026-12-30T00:00:00Z").toEpochMilli();
    static void file(Path root,String rel,long modified,int bytes)throws Exception{
        Path p=root.resolve(rel);Files.createDirectories(p.getParent());Files.write(p,new byte[bytes]);
        if(!p.toFile().setLastModified(modified))throw new AssertionError("Cannot set timestamp "+p);
    }
    static void expect(Path root,String rel,boolean exists){
        if(Files.exists(root.resolve(rel))!=exists)throw new AssertionError(rel+" expected exists="+exists);
    }
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("clearpulse-test"), own=Files.createTempDirectory("clearpulse-own");
        long old=NOW-3*24L*60*60*1000, fresh=NOW-60_000;
        file(root,"Download/stale.tmp",old,100);
        file(root,"Download/in-progress.tmp",fresh,20);
        file(root,"Download/paused.crdownload",old,11);
        file(root,"Download/installer.apk",old,12);
        file(root,"Download/document.pdf",old,13);
        file(root,".cache/old.log",old,23);
        file(root,".cache/notes.txt",old,24);
        file(root,".private/secret.tmp",old,25);
        file(root,"DCIM/photo.jpg",old,31);
        file(root,"DCIM/.thumbnails/.thumbdata4",old,32);
        file(root,"DCIM/.thumbnails/manual.pdf",old,33);
        file(root,"DCIM/.thumbnails/new.jpg",fresh,34);
        file(root,"Android/data/game/cache/save.tmp",old,40);
        file(root,"WhatsApp/Media/save.tmp",old,41);
        file(root,"Documents/important.tmp",old,42);
        file(root,"backups/archive.tmp",old,43);
        file(own,"anything.bin",fresh,50);
        Files.createSymbolicLink(root.resolve("linked.tmp"),root.resolve("Download/document.pdf"));
        JunkEngine.Result r=new JunkEngine(NOW,null).clean(new File[]{own.toFile()},new File[]{root.toFile()});
        for(String cleared:new String[]{"Download/stale.tmp",".cache/old.log","DCIM/.thumbnails/.thumbdata4"})expect(root,cleared,false);
        for(String kept:new String[]{"Download/in-progress.tmp","Download/paused.crdownload","Download/installer.apk","Download/document.pdf",".cache/notes.txt",".private/secret.tmp","DCIM/photo.jpg","DCIM/.thumbnails/manual.pdf","DCIM/.thumbnails/new.jpg","Android/data/game/cache/save.tmp","WhatsApp/Media/save.tmp","Documents/important.tmp","backups/archive.tmp","linked.tmp"})expect(root,kept,true);
        expect(own,"anything.bin",false);
        if(r.files!=4||r.bytes!=205||r.ownBytes!=50||r.tempBytes!=100||r.cacheBytes!=23||r.thumbnailBytes!=32)throw new AssertionError("Wrong removal accounting: "+r.files+" / "+r.bytes);
        System.out.println("PASS: safe junk cleanup, exact byte accounting, protected paths, symlink safety, age thresholds");
    }
}
