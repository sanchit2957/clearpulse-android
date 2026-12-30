package in.clearpulse.cleaner;

import android.app.Activity;
import android.app.AlertDialog;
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
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import java.util.Comparator;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final int BG=Color.rgb(245,247,246), PAPER=Color.WHITE, INK=Color.rgb(19,37,32);
    private static final int MUTED=Color.rgb(93,108,102), GREEN=Color.rgb(7,121,86), DEEP=Color.rgb(10,43,35);
    private static final int MINT=Color.rgb(219,245,233), BORDER=Color.rgb(226,234,229), LIME=Color.rgb(105,235,176);
    private static final int CACHE_REQUEST=401;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private LinearLayout content;
    private TextView liveStatus;
    private boolean busy=false, waitingForSystem=false, measuring=false;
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
        TextView logo=text("✦",26,LIME,true);logo.setGravity(Gravity.CENTER);logo.setBackground(shape(DEEP,13,false));
        brand.addView(logo,new LinearLayout.LayoutParams(dp(48),dp(48)));
        LinearLayout words=column();words.setPadding(dp(13),0,0,0);
        add(words,text("ClearPulse",25,INK,true));gap(words,4);add(words,text("Storage cleaner",13,MUTED,false));
        brand.addView(words,new LinearLayout.LayoutParams(0,-2,1));add(content,brand);gap(content,20);

        LinearLayout hero=card(DEEP,false);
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
            liveStatus=text(waitingForSystem?"Confirm cache clearing in Android's dialog.":"Scanning safe junk files…",14,MUTED,false);
            add(working,liveStatus);
            if(waitingForSystem){gap(working,10);add(working,button("Finish without confirmation",false,()->finishCleanup("System cache cleanup status not confirmed.")));}
            add(content,working);
        }else{
            liveStatus=null;
            LinearLayout action=card(PAPER,true);
            add(action,text(storageAllowed()?"Ready to clean":"Set up storage access",21,INK,true));gap(action,7);
            add(action,text(storageAllowed()?"Permanently removes recognized junk and asks Android to clear supported app caches.":"Allow access to shared storage so ClearPulse can identify disposable files. Your personal files stay protected by the cleanup rules.",14,MUTED,false));
            gap(action,15);
            add(action,button(storageAllowed()?"Clean now":"Allow all files access",true,this::begin));
            if(!storageAllowed()){gap(action,9);add(action,text("Enable “Allow access to manage all files” in Settings, then return.",12,MUTED,false));}
            add(content,action);
        }
        gap(content,16);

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

        LinearLayout permissions=card(PAPER,true);add(permissions,text("Permissions",19,INK,true));gap(permissions,8);
        metric(permissions,"Shared file access",storageAllowed()?"Granted":"Required");line(permissions);
        metric(permissions,"Cache size insights",usageAllowed()?"Granted":"Optional");
        if(!usageAllowed()&&!busy){gap(permissions,8);add(permissions,button("Enable cache insights",false,this::grantInsights));gap(permissions,7);
            add(permissions,text("Optional usage access only estimates cache sizes; no app activity history is collected.",12,MUTED,false));}
        add(content,permissions);gap(content,16);

        if(!busy){
            add(content,button("Find unused apps",false,this::reviewUnused));gap(content,8);
            add(content,button("Review storage in Android",false,()->launchSettings(new Intent(StorageManager.ACTION_MANAGE_STORAGE))));gap(content,8);
            add(content,button("Manage individual app caches",false,()->launchSettings(new Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS))));gap(content,18);
        }
        add(content,text("Protected by design",16,INK,true));gap(content,7);
        add(content,text("No ads, internet access, root or background RAM killing. Deletes recognized junk directly, not to trash. Ordinary photos, documents, downloads, and game saves are not targeted. Android may require individual app cache clearing.",13,MUTED,false));gap(content,8);
        TextView footer=text("ClearPulse 1.0.0 · Free and open source",12,MUTED,false);footer.setGravity(Gravity.CENTER);add(content,footer);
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
