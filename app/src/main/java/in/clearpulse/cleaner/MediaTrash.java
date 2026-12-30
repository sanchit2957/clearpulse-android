package in.clearpulse.cleaner;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import java.util.*;

final class MediaTrash {
    static final class Item{
        final Uri uri;final String key,name;final long bytes;
        Item(Uri u,String key,String n,long b){uri=u;this.key=key;name=n;bytes=b;}
    }
    static final class Scan{
        final List<Item> items=new ArrayList<>();
        int errors;boolean limited;
        long bytes(){long total=0;for(Item i:items)total+=Math.max(0,i.bytes);return total;}
    }
    static Scan scan(Context context){
        Scan result=new Scan();Set<String> ids=new HashSet<>();
        ContentResolver resolver=context.getContentResolver();
        Set<String> volumes;
        try{volumes=MediaStore.getExternalVolumeNames(context);}catch(RuntimeException e){result.errors++;return result;}
        for(String volume:volumes){
            Uri[] collections={MediaStore.Images.Media.getContentUri(volume),MediaStore.Video.Media.getContentUri(volume),
                    MediaStore.Audio.Media.getContentUri(volume),MediaStore.Downloads.getContentUri(volume)};
            for(Uri collection:collections){
                Bundle args=new Bundle();
                args.putInt(MediaStore.QUERY_ARG_MATCH_TRASHED,MediaStore.MATCH_ONLY);
                String[] projection={MediaStore.MediaColumns._ID,MediaStore.MediaColumns.DISPLAY_NAME,MediaStore.MediaColumns.SIZE,MediaStore.MediaColumns.IS_TRASHED};
                try(Cursor c=resolver.query(collection,projection,args,null)){
                    if(c==null){result.errors++;continue;}
                    while(c.moveToNext()){
                        if(result.items.size()>=50_000){result.limited=true;return result;}
                        if(c.getInt(3)!=1)continue; // explicit trash flag only
                        long id=c.getLong(0);String key=volume+":"+id;
                        if(ids.add(key))result.items.add(new Item(ContentUris.withAppendedId(collection,id),key,c.getString(1),c.isNull(2)?0:c.getLong(2)));
                    }
                }catch(RuntimeException e){result.errors++;}
            }
        }
        return result;
    }
}
