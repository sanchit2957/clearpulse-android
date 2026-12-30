import in.clearpulse.cleaner.DeepScanner;
import java.nio.file.*;
import java.io.*;
import java.util.*;

public class DeepScannerTest {
    static final long NOW=System.currentTimeMillis(), OLD=NOW-40L*86400000;
    static Path mk(Path root,String name,long time)throws Exception{
        Path f=root.resolve(name);Files.createDirectories(f.getParent());Files.write(f,new byte[7]);f.toFile().setLastModified(time);return f;
    }
    static void require(boolean v,String msg){if(!v)throw new AssertionError(msg);}
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("cpdeep");
        Path cache=mk(root,"Pictures/.cache/old.bin",OLD),trash=mk(root,"Pictures/.trash/photo.jpg",NOW);
        Path apk=mk(root,"Download/setup.apk",OLD),partial=mk(root,"Download/movie.crdownload",OLD);
        Path temp=mk(root,"Documents/stale.tmp",OLD),log=mk(root,"logs/error.log",OLD);
        Path protectedFile=mk(root,"Android/data/x/cache/old.tmp",OLD),photo=mk(root,"DCIM/photo.jpg",OLD),
             unknown=mk(root,"Documents/.personal/private.bin",OLD),restored=mk(root,"Pictures/.trash/.trashed-123-photo.jpg",OLD),
             recent=mk(root,"Download/current.part",NOW),race=mk(root,"Download/changed.apk",OLD);
        Files.createSymbolicLink(root.resolve("linked.tmp"),photo);
        DeepScanner.Scan found=DeepScanner.scan(new File[]{root.toFile(),root.toFile()},NOW);
        require(found.candidates.size()==7,"Unexpected candidate count "+found.candidates.size());
        require(found.count(DeepScanner.Kind.TRASH)==1,"Trash classification");
        require(found.count(DeepScanner.Kind.APK)==2,"Old installers");
        Files.write(race,new byte[20]);
        DeepScanner.Result result=DeepScanner.delete(found,EnumSet.allOf(DeepScanner.Kind.class),NOW);
        require(result.files==6&&result.bytes==42&&result.changed==1,"Delete count and bytes");
        for(Path f:new Path[]{cache,trash,apk,partial,temp,log})require(!Files.exists(f),"Not deleted "+f);
        for(Path f:new Path[]{protectedFile,photo,unknown,restored,recent,race})require(Files.exists(f),"Protected file removed "+f);
        require(Files.isSymbolicLink(root.resolve("linked.tmp")),"Symlink touched");
        // An unselected category is left untouched.
        Path x=mk(root,"Download/extra.apk",OLD);DeepScanner.Result none=DeepScanner.delete(DeepScanner.scan(new File[]{root.toFile()},NOW),EnumSet.of(DeepScanner.Kind.TEMP),NOW);
        require(none.files==0&&Files.exists(x),"Unselected category removed");
        System.out.println("PASS: deep scan, trash classification, protected paths, exact selections, race checks, byte accounting");
    }
}
