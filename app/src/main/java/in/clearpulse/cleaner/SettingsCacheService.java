package in.clearpulse.cleaner;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.*;

/**
 * A narrowly scoped, opt-in Settings-only helper. It never uses coordinates,
 * gestures, hidden APIs, shell commands, arbitrary clicks, or Clear storage.
 */
public final class SettingsCacheService extends AccessibilityService {
    private static volatile SettingsCacheService instance;
    private static final String SETTINGS="com.android.settings";
    private final Handler handler=new Handler(Looper.getMainLooper());
    static final class Target{
        final String pkg,label;final boolean system;final long cache;
        Target(String p,String l,boolean s,long c){pkg=p;label=l;system=s;cache=c;}
    }
    private List<Target> queue=Collections.emptyList();
    private int index,stage,accepted,disabled,empty,skipped;
    private long deadline,opened,before,verifyUntil,outsideSince;
    private boolean running;
    private final Runnable ticker=this::tick;

    static boolean available(){return instance!=null;}
    static boolean active(){return instance!=null&&instance.running;}
    static boolean start(List<Target> apps){
        SettingsCacheService s=instance;
        if(s==null||s.running||apps.isEmpty())return false;
        s.begin(apps);return true;
    }
    static void cancel(){SettingsCacheService s=instance;if(s!=null&&s.running)s.finish("Stopped by user",false);}
    @Override protected void onServiceConnected(){super.onServiceConnected();instance=this;}
    @Override public void onAccessibilityEvent(AccessibilityEvent event){/* polling only while an explicitly approved sweep is running */}
    @Override public void onInterrupt(){if(running)finish("Interrupted by Android",false);}
    @Override public boolean onUnbind(Intent intent){if(running)finish("Accessibility disabled",false);instance=null;return super.onUnbind(intent);}
    @Override public void onDestroy(){if(running)finish("Accessibility stopped",false);instance=null;handler.removeCallbacksAndMessages(null);super.onDestroy();}

    private static long free(){
        try{return new StatFs(Environment.getDataDirectory().getPath()).getAvailableBytes();}
        catch(RuntimeException e){return -1;}
    }
    private void begin(List<Target> apps){
        queue=new ArrayList<>(apps);index=0;accepted=0;disabled=0;empty=0;skipped=0;before=free();outsideSince=0;
        running=true;next();
    }
    private void next(){
        if(!running)return;
        handler.removeCallbacks(ticker);
        if(index>=queue.size()){finish("Cache sweep finished",true);return;}
        Target target=queue.get(index);
        stage=0;opened=SystemClock.uptimeMillis();deadline=opened+14_000;outsideSince=0;
        try{
            Intent intent=new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+target.pkg))
                    .setPackage(SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(intent);
            handler.postDelayed(ticker,800);
        }catch(RuntimeException e){skipped++;index++;handler.post(this::next);}
    }
    private void advance(){index++;handler.postDelayed(this::next,350);}
    private void tick(){
        if(!running)return;
        long now=SystemClock.uptimeMillis();
        AccessibilityNodeInfo root=null;
        try{root=getRootInActiveWindow();}catch(RuntimeException ignored){}
        String owner=root==null||root.getPackageName()==null?"":root.getPackageName().toString();
        if(!SETTINGS.equals(owner)){
            if(outsideSince==0)outsideSince=now;
            if(now-opened>3500&&now-outsideSince>1800){finish("Stopped after leaving Android Settings",false);return;}
            if(now>=deadline){skipped++;advance();return;}
            handler.postDelayed(ticker,450);return;
        }
        outsideSince=0;
        if(now>=deadline){
            if(stage!=2)skipped++;
            advance();return;
        }
        Target target=queue.get(index);
        // A matching app label must be visible before either action. Never interact with an unrelated screen.
        boolean appVisible=containsExact(root,target.label);
        if(stage==2){
            if(appVisible){
                AccessibilityNodeInfo clear=findUnique(root,"Clear cache");
                if(clear!=null&&!isActionEnabled(clear)){disabled++;advance();return;}
            }
            if(now>=verifyUntil){advance();return;}
        }else if(appVisible){
            AccessibilityNodeInfo clear=findUnique(root,"Clear cache");
            // The presence of a separate Clear storage/data control confirms this is the storage page.
            boolean storagePage=containsExact(root,"Clear storage")||containsExact(root,"Clear data");
            if(clear!=null&&storagePage){
                if(!isActionEnabled(clear)){empty++;advance();return;}
                if(clickExact(clear,"Clear cache",true)){accepted++;stage=2;verifyUntil=now+2500;deadline=now+5000;}
            }else if(stage==0){
                AccessibilityNodeInfo storage=findUnique(root,"Storage & cache");
                String expected="Storage & cache";
                if(storage==null){storage=findUnique(root,"Storage");expected="Storage";}
                if(storage!=null&&clickExact(storage,expected,false)){stage=1;deadline=now+12000;}
            }
        }
        handler.postDelayed(ticker,450);
    }
    private static String norm(CharSequence text){
        return text==null?"":text.toString().trim().replaceAll("\\s+"," ").toLowerCase(Locale.ROOT);
    }
    private static boolean exact(AccessibilityNodeInfo node,String text){
        String n=norm(text);return !n.isEmpty()&&(norm(node.getText()).equals(n)||norm(node.getContentDescription()).equals(n));
    }
    private static List<AccessibilityNodeInfo> matches(AccessibilityNodeInfo root,String text,int limit){
        List<AccessibilityNodeInfo> result=new ArrayList<>();
        if(root==null)return result;
        ArrayDeque<AccessibilityNodeInfo> q=new ArrayDeque<>();q.add(root);int visited=0;
        while(!q.isEmpty()&&visited++<900){
            AccessibilityNodeInfo n=q.removeFirst();
            if(n.isVisibleToUser()&&exact(n,text)){result.add(n);if(result.size()>=limit)break;}
            for(int i=0;i<n.getChildCount();i++){AccessibilityNodeInfo child=n.getChild(i);if(child!=null)q.add(child);}
        }
        return result;
    }
    private static boolean containsExact(AccessibilityNodeInfo root,String text){return !matches(root,text,1).isEmpty();}
    private static AccessibilityNodeInfo findUnique(AccessibilityNodeInfo root,String text){
        List<AccessibilityNodeInfo> list=matches(root,text,2);
        return list.size()==1?list.get(0):null;
    }
    private static boolean danger(AccessibilityNodeInfo node){
        return containsExact(node,"Clear storage")||containsExact(node,"Clear data")||
                containsExact(node,"Force stop")||containsExact(node,"Uninstall")||containsExact(node,"Disable");
    }
    private static boolean isActionEnabled(AccessibilityNodeInfo node){
        if(!node.isEnabled())return false;
        AccessibilityNodeInfo n=node;
        for(int i=0;i<3&&n!=null;i++,n=n.getParent()){
            if(n.isClickable())return n.isEnabled();
        }
        return node.isEnabled();
    }
    private static boolean clickExact(AccessibilityNodeInfo node,String expected,boolean cacheOnly){
        if(!exact(node,expected)||!node.isVisibleToUser()||!node.isEnabled())return false;
        if(cacheOnly&&!norm(expected).equals("clear cache"))return false;
        if(!cacheOnly&&!Set.of("storage & cache","storage").contains(norm(expected)))return false;
        AccessibilityNodeInfo n=node;
        for(int i=0;i<3&&n!=null;i++,n=n.getParent()){
            if(!n.isVisibleToUser()||!n.isEnabled()||danger(n))return false;
            if(n.isClickable()){
                // Parent clicks are allowed only if it contains the exact intended label and no destructive control.
                return containsExact(n,expected)&&n.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            }
        }
        return false;
    }
    private void finish(String status,boolean returnToApp){
        running=false;handler.removeCallbacksAndMessages(null);
        long after=free();
        SharedPreferences prefs=getSharedPreferences("local_summary",MODE_PRIVATE);
        prefs.edit().putString("sweep.status",status).putInt("sweep.selected",queue.size())
                .putInt("sweep.accepted",accepted).putInt("sweep.confirmed",disabled).putInt("sweep.empty",empty)
                .putInt("sweep.skipped",skipped).putInt("sweep.visited",Math.min(queue.size(),index+(index<queue.size()?1:0)))
                .putLong("sweep.before",before).putLong("sweep.after",after).putLong("sweep.time",System.currentTimeMillis()).apply();
        queue=Collections.emptyList();
        if(returnToApp){
            try{startActivity(new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP));}catch(RuntimeException ignored){}
        }
    }
}
