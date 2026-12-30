package in.clearpulse.cleaner;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.*;

public final class DeepScanner {
    public enum Kind {
        CACHE("Hidden cache folders"), TEMP("Stale temporary files"), LOG("Old diagnostic files"),
        PARTIAL("Incomplete downloads"), APK("Old APK installers"), TRASH("Shared recycle bins");
        public final String title; Kind(String title){this.title=title;}
    }
    private static final long DAY=86_400_000L, MAX_ENTRIES=500_000;
    private static final int MAX_CANDIDATES=100_000, MAX_DEPTH=20;
    private static final Set<String> BLOCKED=Set.of("android","whatsapp","telegram","signal","backups","backup","wechat","viber","line","obb");
    private static final Set<String> BIN=Set.of(".trash","trash",".trashed",".recycle","recycle bin","recyclebin",".recyclebin");
    private static final Set<String> BIN_PARENTS=Set.of("download","downloads","dcim","pictures","movies","music","documents","photos");
    private static final Set<String> CACHEDIR=Set.of(".cache",".tmp",".temp",".thumbnails");
    private static final Set<String> LOGDIR=Set.of("logs",".logs","crash","crashlogs","crash_reports","crashes");
    public static final class Candidate {
        final String root,path,relative;
        public final Kind kind;
        public final long bytes,modified;
        Candidate(String root,String path,String relative,Kind kind,long bytes,long modified){
            this.root=root;this.path=path;this.relative=relative;this.kind=kind;this.bytes=bytes;this.modified=modified;
        }
        public String name(){return relative;}
    }
    public static final class Scan {
        public final List<Candidate> candidates=new ArrayList<>();
        public long inspected,skipped; public boolean limited;
        public long count(Kind k){long n=0;for(Candidate c:candidates)if(c.kind==k)n++;return n;}
        public long bytes(Kind k){long n=0;for(Candidate c:candidates)if(c.kind==k)n+=c.bytes;return n;}
    }
    public static final class Result {
        public long bytes,files,failed,changed;
        public final EnumMap<Kind,Long> categoryBytes=new EnumMap<>(Kind.class);
    }
    private record Entry(File file,int depth){}
    private static String lower(String s){return s.toLowerCase(Locale.ROOT);}
    private static String[] parts(String rel){return rel.split(java.util.regex.Pattern.quote(File.separator));}
    private static boolean protectedPath(String[] p){for(String s:p)if(BLOCKED.contains(lower(s)))return true;return false;}
    private static boolean trashPath(String[] p){
        return p.length>0&&(BIN.contains(lower(p[0]))||
                (p.length>1&&BIN_PARENTS.contains(lower(p[0]))&&BIN.contains(lower(p[1]))));
    }
    private static boolean downloadPath(String[] p){return p.length>1&&(lower(p[0]).equals("download")||lower(p[0]).equals("downloads"));}
    private static boolean containsDir(String[] p,Set<String> names){for(int i=0;i<p.length-1;i++)if(names.contains(lower(p[i])))return true;return false;}
    private static boolean allowedDirectory(String[] p){
        if(protectedPath(p))return false;
        if(trashPath(p))return true;
        for(String s:p){
            String n=lower(s);
            if(BIN.contains(n))return false; // unknown/private recycle bins are not inferred
            if(n.startsWith(".")&&!CACHEDIR.contains(n)&&!LOGDIR.contains(n))return false;
        }
        return true;
    }
    static Kind classify(String rel,long modified,long now){
        String[] p=parts(rel);
        if(p.length==0||protectedPath(p))return null;
        String file=lower(p[p.length-1]);
        // Android MediaStore trash is handled with the system's consent flow.
        if(file.startsWith(".trashed-")||file.equals(".nomedia"))return null;
        if(trashPath(p)&&p.length>=2&&(BIN.contains(lower(p[0]))||p.length>=3))return Kind.TRASH;
        if(p.length>1&&!allowedDirectory(Arrays.copyOf(p,p.length-1)))return null;
        if(modified<=0||modified>now)return null;
        long age=now-modified;
        if(age>=2*DAY&&containsDir(p,CACHEDIR)) {
            // Hidden cache folder names alone are not proof; this is an explicitly reviewed candidate.
            return Kind.CACHE;
        }
        if(age>=14*DAY&&(file.endsWith(".tmp")||file.endsWith(".temp")||file.endsWith(".swp")))return Kind.TEMP;
        if(age>=7*DAY&&downloadPath(p)&&(file.endsWith(".part")||file.endsWith(".partial")||file.endsWith(".crdownload")||file.endsWith(".download")))return Kind.PARTIAL;
        if(age>=30*DAY&&downloadPath(p)&&file.endsWith(".apk"))return Kind.APK;
        if(age>=7*DAY&&(p.length==1||downloadPath(p)||containsDir(p,LOGDIR))&&
                (file.endsWith(".log")||file.endsWith(".trace")||file.endsWith(".dmp")||file.endsWith(".hprof")))return Kind.LOG;
        return null;
    }
    public static Scan scan(File[] roots,long now){
        Scan r=new Scan();Set<String> seen=new HashSet<>();
        for(File directory:roots){
            if(directory==null||Thread.currentThread().isInterrupted())continue;
            try{
                if(!directory.isDirectory()||Files.isSymbolicLink(directory.toPath()))continue;
                String root=directory.getCanonicalPath();if(!seen.add(root))continue;
                File[] initial=new File(root).listFiles();if(initial==null){r.skipped++;continue;}
                ArrayDeque<Entry> stack=new ArrayDeque<>();for(File f:initial)stack.push(new Entry(f,1));
                while(!stack.isEmpty()){
                    if(Thread.currentThread().isInterrupted()||r.inspected>=MAX_ENTRIES||r.candidates.size()>=MAX_CANDIDATES){r.limited=true;return r;}
                    Entry e=stack.pop();File f=e.file;r.inspected++;
                    try {
                        String path=f.getAbsolutePath();
                        if(Files.isSymbolicLink(f.toPath())||!path.equals(f.getCanonicalPath())||!path.startsWith(root+File.separator)){r.skipped++;continue;}
                        String rel=path.substring(root.length()+1);
                        if(f.isDirectory()){
                            if(e.depth>=MAX_DEPTH||!allowedDirectory(parts(rel))){r.skipped++;if(e.depth>=MAX_DEPTH)r.limited=true;continue;}
                            File[] children=f.listFiles();if(children==null){r.skipped++;continue;}
                            for(File child:children)stack.push(new Entry(child,e.depth+1));
                        }else if(f.isFile()){
                            long modified=f.lastModified();Kind k=classify(rel,modified,now);
                            if(k!=null)r.candidates.add(new Candidate(root,path,rel,k,f.length(),modified));
                        }
                    }catch(IOException|SecurityException ex){r.skipped++;}
                }
            }catch(IOException|SecurityException ex){r.skipped++;}
        }
        return r;
    }
    /** Deletes the exact reviewed candidates only; never recursively deletes a directory. */
    public static Result delete(Scan scan,Set<Kind> selected,long now){
        Result r=new Result();
        for(Candidate c:scan.candidates){
            if(Thread.currentThread().isInterrupted())break;
            if(!selected.contains(c.kind))continue;
            try{
                File f=new File(c.path);File base=new File(c.root);
                if(!base.getCanonicalPath().equals(c.root)||!f.isFile()||Files.isSymbolicLink(f.toPath())||
                  !f.getCanonicalPath().equals(c.path)||!c.path.startsWith(c.root+File.separator)||
                  f.length()!=c.bytes||f.lastModified()!=c.modified||classify(c.relative,c.modified,now)!=c.kind){r.changed++;continue;}
                if(f.delete()){r.files++;r.bytes+=c.bytes;r.categoryBytes.merge(c.kind,c.bytes,Long::sum);}else r.failed++;
            }catch(IOException|SecurityException e){r.failed++;}
        }
        return r;
    }
}
