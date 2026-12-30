package in.clearpulse.cleaner;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.app.AppOpsManager;
import android.app.usage.StorageStatsManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.StatFs;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.Settings;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import java.util.Comparator;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final int BG=Color.rgb(244,247,249), PAPER=Color.WHITE, INK=Color.rgb(20,34,48);
    private static final int MUTED=Color.rgb(89,104,116), GREEN=Color.rgb(0,125,102), DEEP=Color.rgb(12,35,48);
    private static final int MINT=Color.rgb(222,244,239), BORDER=Color.rgb(225,231,236), LIME=Color.rgb(96,230,194);
    private static final int CACHE_REQUEST=401, TRASH_REQUEST=402;
    private MediaTrash.Scan reviewedTrash;
    private int trashOffset,trashBatch,trashApproved;
    private long trashBefore;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private LinearLayout content;
    private TextView liveStatus;
    private boolean busy=false, waitingForSystem=false, measuring=false, fullFlow=false;
    private SharedPreferences prefs;
    private Report pending, last;
    private Snapshot current=new Snapshot(0,0,-1);
    private static final class Snapshot {
        final long total, free, cache;
        Snapshot(long total,long free,long cache){ this.total=total;this.free=free;this.cache=cache; }
    }
    private static final class Report {
        long before, after, total, cacheBefore=-1, cacheAfter=-1, bytes, files, inspected, failed, skipped;
        long own, thumbs, temp, shared, time;
        boolean limited;
        String system="Not started";
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs=getSharedPreferences("local_summary",MODE_PRIVATE);
        last=readReport("last.");
        pending=readReport("pending.");
        waitingForSystem=pending!=null;
        busy=waitingForSystem;
        getWindow().setStatusBarColor(BG); getWindow().setNavigationBarColor(BG);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        current=readSnapshot(false);
        render();
        refreshStats();
    }

    @Override protected void onResume() {
        super.onResume();
        if(SettingsCacheService.active()) SettingsCacheService.cancel();
        if(!busy) { current=readSnapshot(false); render(); refreshStats(); }
    }
    @Override protected void onDestroy() {
        super.onDestroy();
        worker.shutdownNow();
        handler.removeCallbacksAndMessages(null);
    }

    private void refreshStats(){
        if(busy) return;
        worker.execute(()->{
            Snapshot value=readSnapshot(true);
            runOnUiThread(()->{ if(!busy && !isFinishing() && !isDestroyed()){current=value; render();} });
        });
    }

    private boolean storageAllowed(){return Environment.isExternalStorageManager();}
    private boolean usageAllowed(){
        try {
            AppOpsManager ops=getSystemService(AppOpsManager.class);
            return ops!=null && ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,Process.myUid(),getPackageName())==AppOpsManager.MODE_ALLOWED;
        } catch (RuntimeException e){return false;}
    }
    private Snapshot readSnapshot(boolean cacheQuery){
        long free=0,total=0,cache=-1;
        try {
            StatFs stat=new StatFs(Environment.getDataDirectory().getPath());
            free=stat.getAvailableBytes();total=stat.getTotalBytes();
        } catch(RuntimeException ignored){}
        if(cacheQuery && usageAllowed()) {
            try {
                StorageStatsManager stats=getSystemService(StorageStatsManager.class);
                if(stats!=null) cache=stats.queryStatsForUser(StorageManager.UUID_DEFAULT, Process.myUserHandle()).getCacheBytes();
            } catch (Exception ignored){}
        }
        return new Snapshot(total,free,cache);
    }

    private void grantStorage(){
        try{startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:"+getPackageName())));}
        catch(RuntimeException e){launchSettings(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));}
    }
    private void grantInsights(){
        launchSettings(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
    }
    private void launchSettings(Intent intent){
        try{ startActivity(intent); }
        catch(RuntimeException e){ Toast.makeText(this,"This settings screen is unavailable on your phone.",Toast.LENGTH_LONG).show(); }
    }

    private static final long DAY=24L*60*60*1000;
    private static final class UnusedApp {
        final String pkg,label;final long last,estimated;
        UnusedApp(String pkg,String label,long last,long estimated){this.pkg=pkg;this.label=label;this.last=last;this.estimated=estimated;}
    }
    private void reviewUnused(){
        if(busy)return;
        if(!usageAllowed()){
            new AlertDialog.Builder(this).setTitle("Usage access needed")
              .setMessage("Enable optional usage access to identify user-installed apps that have no recorded use in the last 30 days. No usage history is saved or sent.")
              .setNegativeButton("Cancel",null).setPositiveButton("Open settings",(d,w)->grantInsights()).show();
            return;
        }
        final AlertDialog loading=new AlertDialog.Builder(this).setTitle("Checking installed apps").setMessage("Looking at locally recorded last-use dates…").setCancelable(false).create();
        loading.show();
        worker.execute(()->{
            List<UnusedApp> unused=new ArrayList<>();String error=null;
            try {
                long now=System.currentTimeMillis(),cutoff=now-30*DAY;
                UsageStatsManager usage=getSystemService(UsageStatsManager.class);
                Map<String,UsageStats> history=usage.queryAndAggregateUsageStats(now-90*DAY,now);
                if(history==null||history.isEmpty()) {
                    error="Android did not provide usage history. Use the phone normally and try again later.";
                } else {
                    PackageManager pm=getPackageManager();
                    Intent launcher=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
                    StorageStatsManager sizes=getSystemService(StorageStatsManager.class);
                    Set<String> seen=new HashSet<>();
                    for(ResolveInfo activity:pm.queryIntentActivities(launcher,0)){
                        if(activity.activityInfo==null)continue;
                        String pkg=activity.activityInfo.packageName;
                        if(pkg.equals(getPackageName())||!seen.add(pkg))continue;
                        try{
                            PackageInfo info=pm.getPackageInfo(pkg,0);ApplicationInfo a=info.applicationInfo;
                            if(a==null||(a.flags&(ApplicationInfo.FLAG_SYSTEM|ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0
                                    ||info.firstInstallTime>cutoff||info.lastUpdateTime>cutoff)continue;
                            UsageStats recorded=history.get(pkg);long last=recorded==null?0:recorded.getLastTimeUsed();
                            if(last>cutoff)continue;
                            long estimated=-1;
                            try{android.app.usage.StorageStats st=sizes.queryStatsForPackage(StorageManager.UUID_DEFAULT,pkg,Process.myUserHandle());estimated=st.getAppBytes()+st.getDataBytes();}catch(Exception ignored){}
                            unused.add(new UnusedApp(pkg,String.valueOf(a.loadLabel(pm)),last,estimated));
                        }catch(PackageManager.NameNotFoundException|SecurityException ignored){}
                    }
                    unused.sort(Comparator.comparingLong((UnusedApp a)->a.estimated).reversed());
                }
            }catch(RuntimeException e){error="Android did not allow last-use information on this device.";}
            String message=error;
            runOnUiThread(()->{
                if(isDestroyed()||isFinishing())return;loading.dismiss();
                if(message!=null){new AlertDialog.Builder(this).setTitle("Usage insights unavailable").setMessage(message).setPositiveButton("OK",null).show();return;}
                if(unused.isEmpty()){new AlertDialog.Builder(this).setTitle("No unused apps found").setMessage("No eligible user-installed launcher apps have gone 30 days without recorded use.").setPositiveButton("OK",null).show();return;}
                CharSequence[] labels=new CharSequence[unused.size()];long now=System.currentTimeMillis();
                for(int i=0;i<labels.length;i++){UnusedApp a=unused.get(i);labels[i]=a.label+"  •  "+format(a.estimated)+"\n"+(a.last==0?"No recent use recorded":((now-a.last)/DAY)+" days since last recorded use");}
                new AlertDialog.Builder(this).setTitle("Review unused apps ("+unused.size()+")").setItems(labels,(d,i)->reviewApp(unused.get(i))).setNegativeButton("Close",null).show();
            });
        });
    }
    private void reviewApp(UnusedApp app){
        new AlertDialog.Builder(this).setTitle(app.label)
            .setMessage("Estimated app and data size: "+format(app.estimated)+". No recent use is not proof an app is unnecessary. Uninstalling removes local app data and saved progress, unless independently backed up. Android will ask you to confirm.")
            .setNegativeButton("Cancel",null)
            .setNeutralButton("App info",(d,w)->launchSettings(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+app.pkg))))
            .setPositiveButton("Uninstall",(d,w)->launchSettings(new Intent(Intent.ACTION_DELETE,Uri.parse("package:"+app.pkg))))
            .show();
    }

    private File[] sharedRoots(){
        List<File> roots=new ArrayList<>();
        roots.add(Environment.getExternalStorageDirectory());
        try{
            StorageManager storage=getSystemService(StorageManager.class);
            if(storage!=null)for(StorageVolume v:storage.getStorageVolumes())
                if(Environment.MEDIA_MOUNTED.equals(v.getState())&&v.getDirectory()!=null)roots.add(v.getDirectory());
        }catch(RuntimeException ignored){}
        return roots.toArray(new File[0]);
    }
    private AlertDialog loading(String title,String message){
        AlertDialog d=new AlertDialog.Builder(this).setTitle(title).setMessage(message).setCancelable(false).create();d.show();return d;
    }
    private boolean availableActivity(){return !isDestroyed()&&!isFinishing();}
    private void deepScan(){ runDeepScan(false); }
    private void sharedTrashScan(){ runDeepScan(true); }
    private void runDeepScan(boolean trashOnly){
        if(busy||SettingsCacheService.active())return;
        if(!storageAllowed()){grantStorage();return;}
        AlertDialog wait=loading("Deep storage scan","Inspecting shared storage, hidden cache folders and recycle bins…");
        worker.execute(()->{
            DeepScanner.Scan scan=DeepScanner.scan(sharedRoots(),System.currentTimeMillis());
            runOnUiThread(()->{if(!availableActivity())return;wait.dismiss();showDeepReview(scan,trashOnly);});
        });
    }
    private void showDeepReview(DeepScanner.Scan scan,boolean trashOnly){
        List<DeepScanner.Kind> categories=new ArrayList<>();List<String> labels=new ArrayList<>();
        for(DeepScanner.Kind kind:DeepScanner.Kind.values()){
            if(trashOnly&&kind!=DeepScanner.Kind.TRASH)continue;
            long count=scan.count(kind);if(count==0)continue;
            categories.add(kind);String sample="";
            for(DeepScanner.Candidate c:scan.candidates)if(c.kind==kind){sample=c.name();break;}
            if(sample.length()>65)sample="…"+sample.substring(sample.length()-64);
            labels.add(kind.title+" · "+count+" files · "+format(scan.bytes(kind))+"\nExample: "+sample);
        }
        if(categories.isEmpty()){
            new AlertDialog.Builder(this).setTitle("Deep scan complete").setMessage("No matching reviewable files were found. "+scan.inspected+" entries inspected. Private app data and system-protected paths are not scanned.") .setPositiveButton(fullFlow?"Continue to recycle bins":"Done",(d,w)->afterDeep()).setOnCancelListener(d->fullFlow=false).show();return;
        }
        boolean[] checked=new boolean[categories.size()];
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Review deep cleanup")
            .setMultiChoiceItems(labels.toArray(new CharSequence[0]),checked,(d,i,on)->checked[i]=on)
            .setNegativeButton(fullFlow?"Skip this step":"Cancel",(d,w)->afterDeep()).setNeutralButton("Select all",null).setPositiveButton("Continue",null).create();
        dialog.setOnCancelListener(d->fullFlow=false);
        dialog.setOnShowListener(v->{
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(b->{
                boolean all=true;for(boolean c:checked)if(!c){all=false;break;}
                for(int i=0;i<checked.length;i++){checked[i]=!all;dialog.getListView().setItemChecked(i,!all);}
                dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setText(all?"Select all":"Deselect all");
            });
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(b->{
                EnumSet<DeepScanner.Kind> selected=EnumSet.noneOf(DeepScanner.Kind.class);long n=0,size=0;
                for(int i=0;i<checked.length;i++)if(checked[i]){DeepScanner.Kind k=categories.get(i);selected.add(k);n+=scan.count(k);size+=scan.bytes(k);}
                if(selected.isEmpty()){Toast.makeText(this,"Select at least one category.",Toast.LENGTH_SHORT).show();return;}
                dialog.dismiss();
                String msg="Permanently delete the "+n+" reviewed files ("+format(size)+")? Items will not go to trash. Hidden files and old APKs may still be useful, and trash may include recoverable personal files. Only approve categories you want removed.";
                if(scan.limited)msg+=" The scan reached a safety limit and may not include every candidate.";
                StringBuilder preview=new StringBuilder(msg).append("\n\nSelected examples:\n");
                int shown=0;for(DeepScanner.Candidate c:scan.candidates)if(selected.contains(c.kind)&&shown++<8)preview.append("• ").append(c.name()).append("\n");
                new AlertDialog.Builder(this).setTitle("Confirm permanent deletion").setMessage(preview.toString()).setNegativeButton(fullFlow?"Skip this step":"Cancel",(d,w)->afterDeep())
                    .setOnCancelListener(d->fullFlow=false).setPositiveButton("Delete permanently",(d,w)->performDeep(scan,selected)).show();
            });
        });dialog.show();
    }
    private void performDeep(DeepScanner.Scan scan,Set<DeepScanner.Kind> selected){
        if(!storageAllowed())return;
        AlertDialog wait=loading("Deep cleanup","Deleting reviewed files and measuring storage…");
        worker.execute(()->{
            Snapshot before=readSnapshot(false);DeepScanner.Result r=DeepScanner.delete(scan,selected,System.currentTimeMillis());Snapshot after=readSnapshot(false);
            prefs.edit().putLong("deep.time",System.currentTimeMillis()).putLong("deep.bytes",r.bytes).putLong("deep.files",r.files)
                .putLong("deep.failed",r.failed+r.changed).putLong("deep.delta",after.free-before.free).apply();
            runOnUiThread(()->{
                if(!availableActivity())return;wait.dismiss();current=after;render();refreshStats();
                new AlertDialog.Builder(this).setTitle("Deep cleanup complete").setMessage(format(r.bytes)+" removed · "+r.files+" files\n"+signed(after.free-before.free)+" device free-space change\n"+(r.failed+r.changed)+" files could not be deleted or changed after review.").setPositiveButton(fullFlow?"Continue to recycle bins":"Done",(d,w)->afterDeep()).setOnCancelListener(d->fullFlow=false).show();
            });
        });
    }
    private void afterDeep(){if(fullFlow)reviewMediaTrash();}
    private void afterTrash(){if(fullFlow){fullFlow=false;openCacheSweep();}}
    private void recycleOptions(){
        if(busy)return;
        new AlertDialog.Builder(this).setTitle("Recycle bins").setItems(new String[]{"Android media recycle bin","Shared-storage recycle-bin folders"},(d,i)->{if(i==0)reviewMediaTrash();else sharedTrashScan();}).setNegativeButton("Cancel",null).show();
    }
    private void reviewMediaTrash(){
        if(busy||SettingsCacheService.active())return;
        if(!storageAllowed()){grantStorage();return;}
        AlertDialog wait=loading("Checking Android recycle bin","Looking for media explicitly marked as trashed…");
        worker.execute(()->{
            MediaTrash.Scan scan=MediaTrash.scan(this);
            runOnUiThread(()->{
                if(!availableActivity())return;wait.dismiss();
                if(scan.items.isEmpty()){new AlertDialog.Builder(this).setTitle("No accessible media trash").setMessage("No trashed media were returned by Android. Gallery, cloud, messaging, and other apps may maintain independent recycle bins."+(scan.errors>0?" Some media collections were unavailable.":"")).setPositiveButton(fullFlow?"Continue to app caches":"OK",(d,w)->afterTrash()).setOnCancelListener(d->fullFlow=false).show();return;}
                StringBuilder message=new StringBuilder(scan.items.size()+" trashed media items · "+format(scan.bytes())+" estimated size.\n\n");
                for(int i=0;i<Math.min(5,scan.items.size());i++)message.append("• ").append(scan.items.get(i).name==null?"Media item":scan.items.get(i).name).append("\n");
                message.append("\nAndroid will ask for permission to permanently delete these items. They cannot be restored from trash afterward.");
                if(scan.errors>0||scan.limited)message.append("\nSome collections or items may be inaccessible.");
                new AlertDialog.Builder(this).setTitle("Empty Android recycle bin?").setMessage(message.toString())
                    .setNegativeButton(fullFlow?"Skip this step":"Cancel",(d,w)->afterTrash()).setOnCancelListener(d->fullFlow=false).setPositiveButton("Review Android confirmation",(d,w)->startTrash(scan)).show();
            });
        });
    }
    private void startTrash(MediaTrash.Scan scan){
        reviewedTrash=scan;trashOffset=0;trashApproved=0;trashBefore=readSnapshot(false).free;busy=true;render();nextTrash();
    }
    private void nextTrash(){
        if(reviewedTrash==null){busy=false;render();return;}
        if(trashOffset>=reviewedTrash.items.size()){finishTrash("Android confirmed all requested batches.");return;}
        // Re-query each batch before deletion to avoid permanently deleting a file restored after the review.
        int end=Math.min(trashOffset+400,reviewedTrash.items.size());
        final int first=trashOffset,lastIndex=end;final MediaTrash.Scan snapshot=reviewedTrash;
        worker.execute(()->{
            MediaTrash.Scan currentTrash=MediaTrash.scan(this);Set<String> still=new HashSet<>();for(MediaTrash.Item i:currentTrash.items)still.add(i.key);
            List<Uri> uris=new ArrayList<>();
            for(int i=first;i<lastIndex;i++){MediaTrash.Item item=snapshot.items.get(i);if(still.contains(item.key))uris.add(item.uri);}
            runOnUiThread(()->{
                if(!availableActivity())return;
                trashOffset=lastIndex;trashBatch=uris.size();
                if(uris.isEmpty()){nextTrash();return;}
                try{
                    PendingIntent request=MediaStore.createDeleteRequest(getContentResolver(),uris);
                    startIntentSenderForResult(request.getIntentSender(),TRASH_REQUEST,null,0,0,0);
                }catch(Exception e){finishTrash("Android declined or could not open the delete confirmation.");}
            });
        });
    }
    private void onTrashResult(int result){
        if(reviewedTrash==null){busy=false;render();return;}
        if(result==RESULT_OK){trashApproved+=trashBatch;nextTrash();}else finishTrash("Cancelled; remaining items were not requested.");
    }
    private void finishTrash(String status){
        final MediaTrash.Scan old=reviewedTrash;final int approved=trashApproved;final long before=trashBefore;
        if(old==null){busy=false;render();return;}
        worker.execute(()->{
            MediaTrash.Scan remaining=MediaTrash.scan(this);Snapshot after=readSnapshot(false);
            Set<String> keys=new HashSet<>();for(MediaTrash.Item i:remaining.items)keys.add(i.key);
            long missing=0,bytes=0;
            if(remaining.errors==0&&!remaining.limited)for(MediaTrash.Item i:old.items)if(!keys.contains(i.key)){missing++;bytes+=Math.max(0,i.bytes);}
            final long absent=missing,estimated=bytes;
            prefs.edit().putLong("trash.time",System.currentTimeMillis()).putInt("trash.approved",approved)
                .putLong("trash.absent",absent).putLong("trash.estimate",estimated).putLong("trash.delta",after.free-before)
                .putBoolean("trash.verified",remaining.errors==0&&!remaining.limited).putString("trash.status",status).apply();
            runOnUiThread(()->{
                if(!availableActivity())return;reviewedTrash=null;busy=false;current=after;render();refreshStats();
                new AlertDialog.Builder(this).setTitle("Recycle bin cleanup").setMessage(status+"\n"+approved+" items in approved delete requests.\n"+signed(after.free-before)+" device free-space change."+(remaining.errors==0&&!remaining.limited?"\n"+absent+" previously trashed items no longer listed by Android.":"\nA complete trash rescan was unavailable.")).setPositiveButton(fullFlow?"Continue to app caches":"Done",(d,w)->afterTrash()).setOnCancelListener(d->fullFlow=false).show();
            });
        });
    }
    private void openCacheSweep(){
        if(busy)return;
        if(SettingsCacheService.active()){SettingsCacheService.cancel();render();return;}
        if(!SettingsCacheService.available()){
            new AlertDialog.Builder(this).setTitle("Optional accessibility access")
                .setMessage("ClearPulse can open Android Settings and press the exact Clear cache button for each app you select. The service is limited to Android Settings, does not record screen contents, and never presses Clear storage. Android may restrict this permission for sideloaded apps. Enable the service only if you trust this open-source build.")
                .setNegativeButton("Cancel",null).setPositiveButton("Accessibility settings",(d,w)->launchSettings(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))).show();return;
        }
        AlertDialog wait=loading("Preparing cache sweep","Discovering installed apps and available cache estimates…");
        worker.execute(()->{
            List<SettingsCacheService.Target> targets=new ArrayList<>();PackageManager pm=getPackageManager();
            StorageStatsManager sizes=getSystemService(StorageStatsManager.class);
            try{
                for(ApplicationInfo info:pm.getInstalledApplications(0)){
                    String pkg=info.packageName;
                    if(!info.enabled||pkg.equals(getPackageName())||pkg.equals("android")||pkg.equals("com.android.settings")||pkg.equals("com.android.systemui"))continue;
                    String label=String.valueOf(info.loadLabel(pm));if(label.trim().isEmpty())continue;
                    boolean system=(info.flags&(ApplicationInfo.FLAG_SYSTEM|ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0;long cache=-1;
                    if(usageAllowed()&&sizes!=null)try{cache=sizes.queryStatsForPackage(StorageManager.UUID_DEFAULT,pkg,Process.myUserHandle()).getCacheBytes();}catch(Exception ignored){}
                    targets.add(new SettingsCacheService.Target(pkg,label,system,cache));
                }
            }catch(RuntimeException ignored){}
            targets.sort(Comparator.comparing((SettingsCacheService.Target a)->a.system).thenComparing(Comparator.comparingLong((SettingsCacheService.Target a)->a.cache).reversed()).thenComparing(a->a.label,String.CASE_INSENSITIVE_ORDER));
            runOnUiThread(()->{if(!availableActivity())return;wait.dismiss();reviewSweep(targets);});
        });
    }
    private void reviewSweep(List<SettingsCacheService.Target> targets){
        if(targets.isEmpty()){Toast.makeText(this,"No eligible installed apps found.",Toast.LENGTH_LONG).show();return;}
        CharSequence[] labels=new CharSequence[targets.size()];boolean[] checked=new boolean[targets.size()];
        for(int i=0;i<targets.size();i++){
            SettingsCacheService.Target a=targets.get(i);checked[i]=!a.system;
            labels[i]=a.label+(a.system?" · system":"")+"\n"+(a.cache>=0?format(a.cache)+" estimated cache":a.pkg);
        }
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Select apps for cache sweep")
            .setMultiChoiceItems(labels,checked,(d,i,on)->checked[i]=on).setNegativeButton("Cancel",null)
            .setNeutralButton("Select all",null).setPositiveButton("Start sweep",null).create();
        dialog.setOnShowListener(v->{
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(b->{
                boolean all=true;for(boolean check:checked)if(!check){all=false;break;}
                for(int i=0;i<checked.length;i++){checked[i]=!all;dialog.getListView().setItemChecked(i,!all);}
                dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setText(all?"Select all":"Deselect all");
            });
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(b->{
                List<SettingsCacheService.Target> chosen=new ArrayList<>();
                for(int i=0;i<checked.length;i++)if(checked[i])chosen.add(targets.get(i));
                if(chosen.isEmpty()){Toast.makeText(this,"Select at least one app.",Toast.LENGTH_SHORT).show();return;}
                dialog.dismiss();
                new AlertDialog.Builder(this).setTitle("Start cache sweep?")
                    .setMessage("ClearPulse will open the storage screen for "+chosen.size()+" selected apps and use only the English Clear cache control. Keep the screen unlocked. To stop, leave Android Settings and return to ClearPulse. Unsupported screens will be skipped. Caches may rebuild later.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Start",(d,w)->{
                        if(!SettingsCacheService.start(chosen))Toast.makeText(this,"Enable the ClearPulse accessibility service first.",Toast.LENGTH_LONG).show();
                        else render();
                    }).show();
            });
        });dialog.show();
    }

    private void beginQuick(){fullFlow=false;begin();}
    private void beginFull(){
        if(busy)return;
        if(!storageAllowed()){grantStorage();return;}
        new AlertDialog.Builder(this).setTitle("Full cleanup").setMessage("Run quick junk removal, review deep files and shared recycle bins, review Android media trash, then optionally sweep selected app caches. You can skip each review or cancel Android confirmations. Your ordinary files and app data are not automatically deleted.")
            .setNegativeButton("Cancel",null).setPositiveButton("Start full cleanup",(d,w)->{fullFlow=true;begin();}).show();
    }
    private void begin(){
        if(busy) return;
        if(!storageAllowed()){grantStorage();return;}
        busy=true; pending=null; render();
        if(liveStatus!=null) liveStatus.setText("Checking storage…");
        worker.execute(()->{
            Snapshot initial=readSnapshot(true);
            Report r=new Report();r.before=initial.free;r.total=initial.total;r.cacheBefore=initial.cache;
            List<File> own=new ArrayList<>(),roots=new ArrayList<>();
            own.add(getCacheDir());
            File[] external=getExternalCacheDirs(); if(external!=null) for(File f:external) if(f!=null) own.add(f);
            roots.add(Environment.getExternalStorageDirectory());
            try {
                StorageManager storage=getSystemService(StorageManager.class);
                if(storage!=null) for(StorageVolume volume:storage.getStorageVolumes()){
                    if(Environment.MEDIA_MOUNTED.equals(volume.getState()) && volume.getDirectory()!=null) roots.add(volume.getDirectory());
                }
            } catch(RuntimeException ignored){}
            JunkEngine.Result result=new JunkEngine(System.currentTimeMillis(),(checked,removed,bytes)->{
                runOnUiThread(()->{
                    if(!isDestroyed() && liveStatus!=null) liveStatus.setText("Checked "+checked+" entries · removed "+format(bytes));
                });
            }).clean(own.toArray(new File[0]),roots.toArray(new File[0]));
            r.bytes=result.bytes;r.files=result.files;r.inspected=result.inspected;r.failed=result.failed;r.skipped=result.skipped;
            r.own=result.ownBytes;r.thumbs=result.thumbnailBytes;r.temp=result.tempBytes;r.shared=result.cacheBytes;r.limited=result.limited;
            r.time=System.currentTimeMillis();
            r.system="Waiting for Android confirmation";
            runOnUiThread(()->{
                if(isFinishing()||isDestroyed())return;
                pending=r;
                writeReport("pending.",r);
                launchSystemCache();
            });
        });
    }

    private void launchSystemCache(){
        if(pending==null) return;
        if(!storageAllowed()){finishCleanup("Storage access revoked; system cleanup not run.");return;}
        waitingForSystem=true;
        if(liveStatus!=null) liveStatus.setText("Confirm cache clearing in Android's dialog.");
        try{
            startActivityForResult(new Intent(StorageManager.ACTION_CLEAR_APP_CACHE),CACHE_REQUEST);
        }catch(RuntimeException e){waitingForSystem=false;finishCleanup("Android cache dialog unavailable on this device.");}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==TRASH_REQUEST){onTrashResult(result);return;}
        if(request!=CACHE_REQUEST) return;
        waitingForSystem=false;
        finishCleanup(result==RESULT_OK ? "Android reported cache cleanup complete." :
                result==RESULT_CANCELED ? "Android cache cleanup cancelled or not completed." :
                "Android returned an error; system cache cleanup not confirmed.");
    }
    private void finishCleanup(String status){
        if(measuring)return;
        Report r=pending;
        if(r==null) {busy=false;render();return;}
        r.system=status;
        measuring=true;busy=true;
        if(liveStatus!=null)liveStatus.setText("Measuring storage after cleanup…");
        handler.postDelayed(()->{
            if(isDestroyed())return;
            worker.execute(()->{
                Snapshot end=readSnapshot(true);
                r.after=end.free;r.cacheAfter=end.cache;
                runOnUiThread(()->{
                    if(isDestroyed())return;
                    current=end;last=r;pending=null;busy=false;waitingForSystem=false;measuring=false;
                    writeReport("last.",last);clearReport("pending.");
                    render();
                    if(fullFlow)handler.postDelayed(this::deepScan,250);
                });
            });
        },650);
    }

    private Report readReport(String p){
        if(!prefs.contains(p+"time"))return null;
        Report r=new Report();r.time=prefs.getLong(p+"time",0);
        r.before=prefs.getLong(p+"before",0);r.after=prefs.getLong(p+"after",0);r.total=prefs.getLong(p+"total",0);
        r.cacheBefore=prefs.getLong(p+"cb",-1);r.cacheAfter=prefs.getLong(p+"ca",-1);
        r.bytes=prefs.getLong(p+"bytes",0);r.files=prefs.getLong(p+"files",0);r.inspected=prefs.getLong(p+"inspected",0);
        r.failed=prefs.getLong(p+"failed",0);r.skipped=prefs.getLong(p+"skipped",0);
        r.own=prefs.getLong(p+"own",0);r.thumbs=prefs.getLong(p+"thumbs",0);
        r.temp=prefs.getLong(p+"temp",0);r.shared=prefs.getLong(p+"shared",0);
        r.limited=prefs.getBoolean(p+"limited",false);r.system=prefs.getString(p+"system","Unknown");
        return r;
    }
    private void writeReport(String p, Report r){
        prefs.edit().putLong(p+"time",r.time).putLong(p+"before",r.before).putLong(p+"after",r.after)
            .putLong(p+"total",r.total).putLong(p+"cb",r.cacheBefore).putLong(p+"ca",r.cacheAfter)
            .putLong(p+"bytes",r.bytes).putLong(p+"files",r.files).putLong(p+"inspected",r.inspected)
            .putLong(p+"failed",r.failed).putLong(p+"skipped",r.skipped).putLong(p+"own",r.own)
            .putLong(p+"thumbs",r.thumbs).putLong(p+"temp",r.temp).putLong(p+"shared",r.shared)
            .putBoolean(p+"limited",r.limited).putString(p+"system",r.system).apply();
    }
    private void clearReport(String p){
        SharedPreferences.Editor editor=prefs.edit();
        for(String key:prefs.getAll().keySet()) if(key.startsWith(p))editor.remove(key);
        editor.apply();
    }

    private int dp(float n){return (int)(n*getResources().getDisplayMetrics().density+0.5f);}
    private TextView text(String s,int sp,int color,boolean strong){
        TextView view=new TextView(this);view.setText(s);view.setTextSize(sp);view.setTextColor(color);
        view.setTypeface(Typeface.create("sans-serif",strong?Typeface.BOLD:Typeface.NORMAL));
        view.setIncludeFontPadding(false);view.setLineSpacing(dp(3),1f);return view;
    }
    private LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    private GradientDrawable shape(int color,int corner,boolean stroke){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(corner));if(stroke)d.setStroke(dp(1),BORDER);return d;
    }
    private void gap(LinearLayout l,int size){View v=new View(this);l.addView(v,new LinearLayout.LayoutParams(1,dp(size)));}
    private void line(LinearLayout l){View v=new View(this);v.setBackgroundColor(BORDER);l.addView(v,new LinearLayout.LayoutParams(-1,dp(1)));}
    private void add(LinearLayout l,View v){l.addView(v,new LinearLayout.LayoutParams(-1,-2));}
    private LinearLayout card(int color,boolean border){LinearLayout l=column();l.setPadding(dp(20),dp(18),dp(20),dp(18));l.setBackground(shape(color,24,border));return l;}
    private Button button(String label,boolean primary,Runnable action){
        Button b=new Button(this);b.setText(label);b.setAllCaps(false);b.setTextSize(16);b.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));
        b.setTextColor(primary?Color.WHITE:GREEN);b.setMinHeight(dp(54));b.setPadding(dp(18),dp(12),dp(18),dp(12));b.setStateListAnimator(null);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(primary?0x33FFFFFF:0x22077956),shape(primary?GREEN:MINT,16,false),null));
        b.setOnClickListener(v->action.run());return b;
    }
    private void metric(LinearLayout parent,String label,String value){
        LinearLayout r=row();TextView a=text(label,14,MUTED,false), b=text(value,14,INK,true);b.setGravity(Gravity.END);
        r.addView(a,new LinearLayout.LayoutParams(0,-2,1));r.addView(b,new LinearLayout.LayoutParams(0,-2,1));
        r.setPadding(0,dp(10),0,dp(10));add(parent,r);
    }
    private String format(long bytes){
        if(bytes<0)return "Unavailable";
        String[] u={"B","KB","MB","GB","TB"};double v=bytes;int i=0;
        while(v>=1000&&i<u.length-1){v/=1000;i++;}
        return String.format(Locale.US,i==0?"%.0f %s":v>=100?"%.0f %s":v>=10?"%.1f %s":"%.2f %s",v,u[i]);
    }
    private String signed(long bytes){return bytes<0?"−"+format(-bytes):bytes>0?"+"+format(bytes):format(0);}
    private void render(){
        if(isDestroyed())return;
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(BG);
        content=column();content.setPadding(dp(20),dp(12),dp(20),dp(24));scroll.addView(content,new ScrollView.LayoutParams(-1,-2));
        scroll.setOnApplyWindowInsetsListener((v,insets)->{
            Insets sys=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(sys.left,sys.top,sys.right,sys.bottom);
            return WindowInsets.CONSUMED;
        });
        setContentView(scroll);
        LinearLayout brand=row();
        android.widget.ImageView logo=new android.widget.ImageView(this);logo.setImageResource(R.drawable.ic_launcher);logo.setBackground(shape(DEEP,14,false));logo.setClipToOutline(true);logo.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);logo.setContentDescription("ClearPulse logo");
        brand.addView(logo,new LinearLayout.LayoutParams(dp(48),dp(48)));
        LinearLayout words=column();words.setPadding(dp(13),0,0,0);
        add(words,text("ClearPulse",25,INK,true));gap(words,4);add(words,text("Device care",13,MUTED,false));
        brand.addView(words,new LinearLayout.LayoutParams(0,-2,1));add(content,brand);gap(content,20);

        LinearLayout hero=card(DEEP,false); GradientDrawable gradient=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xFF102C40,0xFF0B504D});gradient.setCornerRadius(dp(28));hero.setBackground(gradient);
        add(hero,text("DEVICE STORAGE",12,LIME,true));gap(hero,12);
        LinearLayout storageRow=row();LinearLayout main=column();
        add(main,text(format(current.free),34,Color.WHITE,true));gap(main,6);
        add(main,text("available of "+format(current.total),14,0xFFB8D4C9,false));
        storageRow.addView(main,new LinearLayout.LayoutParams(0,-2,1));
        float used=current.total>0?Math.max(0,Math.min(1f,(current.total-current.free)/(float)current.total)):0;
        Ring ring=new Ring(used);ring.setContentDescription(Math.round(used*100)+" percent used");
        storageRow.addView(ring,new LinearLayout.LayoutParams(dp(100),dp(100)));add(hero,storageRow);gap(hero,14);
        View bar=new View(this);bar.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,new int[]{LIME,0xFF4EC7A3}));
        LinearLayout track=row();track.setClipToOutline(true);track.setBackground(shape(0xFF315C50,6,false));
        track.addView(bar,new LinearLayout.LayoutParams(0,dp(8),Math.max(0.001f,used)));
        View rest=new View(this);track.addView(rest,new LinearLayout.LayoutParams(0,dp(8),Math.max(0.001f,1-used)));add(hero,track);
        if(current.cache>=0){gap(hero,12);add(hero,text("Estimated app cache: "+format(current.cache),13,0xFFB8D4C9,false));}
        add(content,hero);gap(content,18);

        if(busy){
            LinearLayout working=card(PAPER,true);add(working,text("Cleaning your phone",21,INK,true));gap(working,10);
            ProgressBar progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);progress.setIndeterminate(true);
            progress.setIndeterminateTintList(ColorStateList.valueOf(GREEN));add(working,progress);gap(working,12);
            liveStatus=text(reviewedTrash!=null?"Review Android’s permanent-delete confirmation.":waitingForSystem?"Confirm cache clearing in Android's dialog.":"Scanning safe junk files…",14,MUTED,false);
            add(working,liveStatus);
            if(waitingForSystem){gap(working,10);add(working,button("Finish without confirmation",false,()->finishCleanup("System cache cleanup status not confirmed.")));}
            add(content,working);
        }else{
            liveStatus=null;
            LinearLayout action=card(PAPER,true);
            add(action,text(storageAllowed()?"Clean your device":"Set up storage access",21,INK,true));gap(action,7);
            add(action,text(storageAllowed()?"Choose a complete guided cleanup or remove recognized junk quickly.":"Allow access to shared storage so ClearPulse can identify disposable files. Your personal files stay protected by the cleanup rules.",14,MUTED,false));
            gap(action,15);
            add(action,button(storageAllowed()?"Start full cleanup":"Allow all files access",true,this::beginFull));
            if(storageAllowed()){gap(action,9);add(action,button("Quick clean",false,this::beginQuick));}
            if(!storageAllowed()){gap(action,9);add(action,text("Enable “Allow access to manage all files” in Settings, then return.",12,MUTED,false));}
            add(content,action);
        }
        gap(content,16);

        if(!busy){
            add(content,text("Advanced cleanup",20,INK,true));gap(content,11);
            add(content,toolCard("scan","Deep file scan","Hidden cache folders, old installers, logs and incomplete downloads.",this::deepScan));gap(content,10);
            add(content,toolCard("trash","Empty recycle bins","Android media trash and shared-storage bins.",this::recycleOptions));gap(content,10);
            add(content,toolCard("cache",SettingsCacheService.active()?"Stop cache sweep":"App cache sweep",SettingsCacheService.active()?"Stop the active Settings session.":"Clear individual app caches with optional guided Settings automation.",this::openCacheSweep));gap(content,10);
            add(content,toolCard("apps","Unused apps","Review apps with no recent recorded use.",this::reviewUnused));gap(content,17);
        }
        if(last!=null){
            LinearLayout report=card(PAPER,true);
            add(report,text("Last cleanup",21,INK,true));gap(report,12);
            add(report,text(format(last.bytes),31,GREEN,true));gap(report,4);
            add(report,text("Recognized junk deleted · "+last.files+" files",14,MUTED,false));
            gap(report,10);line(report);
            metric(report,"Device free space change",signed(last.after-last.before));line(report);
            metric(report,"Before → after",format(last.before)+" → "+format(last.after));line(report);
            if(last.total>0){double pp=(last.after-last.before)*100d/last.total;metric(report,"Free-space headroom",String.format(Locale.US,"%+.2f pp",pp));line(report);}
            if(last.cacheBefore>=0&&last.cacheAfter>=0){metric(report,"Estimated cache reduction",signed(last.cacheBefore-last.cacheAfter));line(report);}
            metric(report,"Entries inspected",Long.toString(last.inspected));
            line(report);metric(report,"Temporary files",format(last.temp));
            line(report);metric(report,"Generated thumbnails",format(last.thumbs));
            line(report);metric(report,"Hidden cache artifacts",format(last.shared));
            line(report);metric(report,"ClearPulse local cache",format(last.own));
            if(last.failed>0){line(report);metric(report,"Files not deleted",Long.toString(last.failed));}
            gap(report,4);add(report,text(last.system,13,MUTED,false));
            if(last.limited){gap(report,5);add(report,text("Scan stopped at a safety limit; not all paths could be checked.",13,MUTED,false));}
            gap(report,7);add(report,text("Storage readings may change as other apps run. Speed and FPS are not measured.",12,MUTED,false));
            add(content,report);gap(content,16);
        }

        if(prefs.contains("deep.time")||prefs.contains("trash.time")||prefs.contains("sweep.time")){
            LinearLayout advanced=card(PAPER,true);add(advanced,text("Advanced cleanup results",19,INK,true));gap(advanced,8);
            if(prefs.contains("deep.time")){
                metric(advanced,"Deep files deleted",Long.toString(prefs.getLong("deep.files",0)));
                metric(advanced,"Deep junk removed",format(prefs.getLong("deep.bytes",0)));
                metric(advanced,"Device storage change",signed(prefs.getLong("deep.delta",0)));line(advanced);
            }
            if(prefs.contains("trash.time")){
                metric(advanced,"Trash delete requests approved",Integer.toString(prefs.getInt("trash.approved",0)));
                if(prefs.getBoolean("trash.verified",false))metric(advanced,"No longer listed as trashed",Long.toString(prefs.getLong("trash.absent",0)));
                metric(advanced,"Device storage change",signed(prefs.getLong("trash.delta",0)));line(advanced);
            }
            if(prefs.contains("sweep.time")){
                metric(advanced,"Cache clear actions accepted",Integer.toString(prefs.getInt("sweep.accepted",0)));
                metric(advanced,"Clear cache disabled after action",Integer.toString(prefs.getInt("sweep.confirmed",0)));
                metric(advanced,"Already disabled",Integer.toString(prefs.getInt("sweep.empty",0)));
                metric(advanced,"Unsupported/skipped",Integer.toString(prefs.getInt("sweep.skipped",0)));
                long a=prefs.getLong("sweep.before",-1),b=prefs.getLong("sweep.after",-1);
                if(a>=0&&b>=0)metric(advanced,"Device storage change",signed(b-a));
                add(advanced,text(prefs.getString("sweep.status","Sweep ended"),12,MUTED,false));
            }
            add(content,advanced);gap(content,16);
        }
        LinearLayout permissions=card(PAPER,true);add(permissions,text("Permissions",19,INK,true));gap(permissions,8);
        metric(permissions,"Shared file access",storageAllowed()?"Granted":"Required");line(permissions);
        metric(permissions,"Cache size insights",usageAllowed()?"Granted":"Optional");line(permissions);metric(permissions,"Settings cache helper",SettingsCacheService.available()?"Enabled":"Optional");
        if(!usageAllowed()&&!busy){gap(permissions,8);add(permissions,button("Enable cache insights",false,this::grantInsights));gap(permissions,7);
            add(permissions,text("Optional usage access only estimates cache sizes; no app activity history is collected.",12,MUTED,false));}
        add(content,permissions);gap(content,16);

        if(!busy){
            add(content,button("Review storage in Android",false,()->launchSettings(new Intent(StorageManager.ACTION_MANAGE_STORAGE))));gap(content,8);
            add(content,button("Manage individual app caches",false,()->launchSettings(new Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS))));gap(content,18);
        }
        add(content,text("Protected by design",16,INK,true));gap(content,7);
        add(content,text("Offline by design. Quick cleanup preserves personal data; deep cleanup requires review. Accessibility is limited to Android Settings during a user-started session. Private app files and cloud recycle bins remain protected.",13,MUTED,false));gap(content,8);
        TextView footer=text("ClearPulse 1.1.0 · Free and open source",12,MUTED,false);footer.setGravity(Gravity.CENTER);add(content,footer);
    }

    private LinearLayout toolCard(String icon,String title,String subtitle,Runnable action){
        LinearLayout shell=row();shell.setPadding(dp(15),dp(15),dp(15),dp(15));shell.setBackground(new RippleDrawable(ColorStateList.valueOf(0x16007D66),shape(PAPER,20,true),null));
        ToolIcon glyph=new ToolIcon(icon);glyph.setBackground(shape(MINT,15,false));shell.addView(glyph,new LinearLayout.LayoutParams(dp(48),dp(48)));
        LinearLayout words=column();words.setPadding(dp(14),0,dp(10),0);add(words,text(title,16,INK,true));gap(words,5);add(words,text(subtitle,13,MUTED,false));
        shell.addView(words,new LinearLayout.LayoutParams(0,-2,1));
        TextView arrow=text("›",27,GREEN,false);arrow.setGravity(Gravity.CENTER);shell.addView(arrow,new LinearLayout.LayoutParams(dp(22),-2));
        shell.setFocusable(true);shell.setClickable(true);shell.setContentDescription(title+". "+subtitle);shell.setOnClickListener(v->action.run());
        return shell;
    }
    private final class ToolIcon extends View{
        private final String name;private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        ToolIcon(String n){super(MainActivity.this);name=n;}
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);c.save();c.translate(getWidth()/2f,getHeight()/2f);float scale=dp(1);c.scale(scale,scale);
            p.setColor(GREEN);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.8f);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
            if(name.equals("scan")){c.drawCircle(-2,-2,7,p);c.drawLine(3,3,10,10,p);c.drawLine(-5,-2,1,-2,p);c.drawLine(-2,-5,-2,1,p);}
            else if(name.equals("trash")){c.drawLine(-10,-7,10,-7,p);c.drawLine(-4,-10,4,-10,p);c.drawRoundRect(-7,-7,7,10,2,2,p);c.drawLine(-3,-3,-3,6,p);c.drawLine(3,-3,3,6,p);}
            else if(name.equals("cache")){c.drawArc(-10,-10,10,10,-150,245,false,p);c.drawLine(10,-1,10,-7,p);c.drawLine(10,-1,4,-2,p);c.drawLine(-3,3,1,-4,p);c.drawLine(1,-4,2,2,p);c.drawLine(2,2,6,1,p);}
            else{for(int y=-9;y<=3;y+=12)for(int x=-9;x<=3;x+=12)c.drawRoundRect(x,y,x+7,y+7,1.5f,1.5f,p);}
            c.restore();
        }
    }

    private final class Ring extends View{
        final float used;final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        Ring(float used){super(MainActivity.this);this.used=used;}
        @Override public void onDraw(Canvas c){
            super.onDraw(c);float cx=getWidth()/2f,cy=getHeight()/2f,r=Math.min(cx,cy)-dp(6);
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(7));paint.setStrokeCap(Paint.Cap.ROUND);paint.setColor(0xFF315C50);
            c.drawCircle(cx,cy,r,paint);paint.setColor(LIME);
            RectF a=new RectF(cx-r,cy-r,cx+r,cy+r);c.drawArc(a,-90,360*used,false,paint);
            paint.setStyle(Paint.Style.FILL);paint.setColor(Color.WHITE);paint.setTextAlign(Paint.Align.CENTER);
            paint.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));paint.setTextSize(dp(23));
            c.drawText(Math.round(used*100)+"%",cx,cy-dp(2),paint);
            paint.setColor(0xFFB8D4C9);paint.setTypeface(Typeface.DEFAULT);paint.setTextSize(dp(10));c.drawText("used",cx,cy+dp(13),paint);
        }
    }
}
