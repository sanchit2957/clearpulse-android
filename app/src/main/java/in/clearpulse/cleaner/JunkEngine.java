package in.clearpulse.cleaner;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Conservative, local-only cleaner. This class does not depend on Android APIs. */
public final class JunkEngine {
    private static final long TWO_DAYS = 48L * 60 * 60 * 1000;
    private static final long TEN_MINUTES = 10L * 60 * 1000;
    private static final int MAX_DEPTH = 18;
    private static final long MAX_INSPECTED = 500_000;
    private static final Set<String> PROTECTED = new HashSet<>(Arrays.asList(
            "android", "whatsapp", "telegram", "signal", "backups", "backup",
            ".trash", ".trashed", "trash", ".recycle", "recycle bin", "recyclebin",
            "documents", "recordings", "music", "audiobooks", "podcasts", "ringtones",
            "alarms", "notifications", "dcim", "pictures", "movies", "photos", "videos"));
    private static final Set<String> THUMBNAIL_PARENTS = new HashSet<>(Arrays.asList("dcim","pictures","movies"));
    private static final Set<String> CACHE_FOLDERS = new HashSet<>(Arrays.asList(".cache",".tmp",".temp"));
    private final long now;
    private final Progress progress;
    public interface Progress { void update(long inspected, long removed, long bytes); }
    public static final class Result {
        public long files, bytes, inspected, skipped, failed;
        public long ownBytes, thumbnailBytes, tempBytes, cacheBytes;
        public boolean limited;
    }
    private enum Kind { OWN, THUMBNAIL, TEMP, CACHE, NONE }
    private static final class Node {
        final File file; final int depth;
        Node(File file, int depth) { this.file=file; this.depth=depth; }
    }
    public JunkEngine(long now, Progress progress) { this.now=now; this.progress=progress; }

    /** Own cache directories only, plus strictly classified shared-storage files. */
    public Result clean(File[] ownCaches, File[] sharedRoots) {
        Result r = new Result();
        Set<String> visitedRoots = new HashSet<>();
        if (ownCaches != null) for (File root : ownCaches) visitRoot(root, true, r, visitedRoots);
        if (sharedRoots != null) for (File root : sharedRoots) visitRoot(root, false, r, visitedRoots);
        update(r);
        return r;
    }

    private void visitRoot(File root, boolean own, Result r, Set<String> visitedRoots) {
        if (root == null || r.inspected >= MAX_INSPECTED) return;
        try {
            if (!root.isDirectory() || Files.isSymbolicLink(root.toPath())) return;
            String base = root.getCanonicalPath();
            if (!visitedRoots.add(base)) return;
            root = new File(base);
            ArrayDeque<Node> pending = new ArrayDeque<>();
            File[] initial = root.listFiles();
            if (initial == null) { r.skipped++; return; }
            for (File f : initial) pending.push(new Node(f, 1));
            while (!pending.isEmpty()) {
                if (Thread.currentThread().isInterrupted() || r.inspected >= MAX_INSPECTED) {
                    r.limited=true; break;
                }
                Node node = pending.pop();
                File f = node.file;
                r.inspected++;
                if (r.inspected % 500 == 0) update(r);
                try {
                    String absolute = f.getAbsolutePath();
                    // No following symlinks anywhere, even through a raced ancestor.
                    if (Files.isSymbolicLink(f.toPath()) || !f.getCanonicalPath().equals(absolute)
                            || !absolute.startsWith(base + File.separator)) { r.skipped++; continue; }
                    String relative = absolute.substring(base.length()+1);
                    String[] parts = relative.split(java.util.regex.Pattern.quote(File.separator));
                    if (f.isDirectory()) {
                        if (node.depth >= MAX_DEPTH || (!own && !allowedDirectory(parts))) {
                            if (node.depth >= MAX_DEPTH) r.limited = true;
                            r.skipped++; continue;
                        }
                        File[] children = f.listFiles();
                        if (children == null) { r.skipped++; continue; }
                        for (File child: children) pending.push(new Node(child, node.depth+1));
                    } else if (f.isFile()) {
                        Kind kind = own ? Kind.OWN : classify(relative, f.lastModified(), now);
                        if (kind == Kind.NONE) continue;
                        long oldTime = f.lastModified(), oldSize = f.length();
                        // Recheck the path and metadata immediately before deleting.
                        if (!f.isFile() || Files.isSymbolicLink(f.toPath())
                                || !f.getCanonicalPath().equals(absolute)
                                || f.lastModified()!=oldTime || f.length()!=oldSize
                                || (!own && classify(relative, oldTime, now)!=kind)) {
                            r.skipped++; continue;
                        }
                        if (f.delete()) {
                            r.files++; r.bytes+=oldSize;
                            switch(kind) {
                                case OWN: r.ownBytes+=oldSize; break;
                                case THUMBNAIL: r.thumbnailBytes+=oldSize; break;
                                case TEMP: r.tempBytes+=oldSize; break;
                                case CACHE: r.cacheBytes+=oldSize; break;
                                default: break;
                            }
                        } else { r.failed++; }
                    }
                } catch (IOException | SecurityException e) { r.skipped++; }
            }
        } catch (IOException | SecurityException e) { r.skipped++; }
    }

    private static boolean allowedDirectory(String[] p) {
        String first=lower(p[0]);
        // Visit only the specific generated thumbnail directory of media folders.
        if (THUMBNAIL_PARENTS.contains(first)) {
            return p.length==1 || (p.length>=2 && lower(p[1]).equals(".thumbnails"));
        }
        for (String s:p) if (PROTECTED.contains(lower(s))) return false;
        // Avoid hidden system metadata unless it is an explicit cache/temp folder.
        for (String s:p) if (s.startsWith(".") && !CACHE_FOLDERS.contains(lower(s))) return false;
        return true;
    }

    private static Kind classify(String relative, long modified, long now) {
        if (modified<=0 || modified>now) return Kind.NONE;
        String[] p=relative.split(java.util.regex.Pattern.quote(File.separator));
        String first=lower(p[0]), name=lower(p[p.length-1]);
        if (p.length>=3 && THUMBNAIL_PARENTS.contains(first) && lower(p[1]).equals(".thumbnails")
                && now-modified>=TEN_MINUTES) {
            // Known gallery thumbnail cache files; never arbitrary documents in this folder.
            if (name.startsWith(".thumbdata") || name.endsWith(".jpg") || name.endsWith(".jpeg")
                    || name.endsWith(".png") || name.endsWith(".webp") || name.endsWith(".tmp"))
                return Kind.THUMBNAIL;
        }
        if (p.length>1 && !allowedDirectory(Arrays.copyOf(p,p.length-1))) return Kind.NONE;
        if (THUMBNAIL_PARENTS.contains(first) || now-modified<TWO_DAYS) return Kind.NONE;
        // Explicit temporary extensions only; no interrupted downloads, APKs, logs, or archives.
        if (name.endsWith(".tmp") || name.endsWith(".temp")) return Kind.TEMP;
        // Explicit root-level hidden cache folders; only clearly generated cache/log artifacts.
        if (p.length>=2 && CACHE_FOLDERS.contains(first) &&
                (name.endsWith(".cache") || name.endsWith(".log") || name.endsWith(".bak.tmp"))) return Kind.CACHE;
        return Kind.NONE;
    }
    private static String lower(String s) { return s.toLowerCase(Locale.ROOT); }
    private void update(Result r) { if(progress != null) progress.update(r.inspected,r.files,r.bytes); }
}
