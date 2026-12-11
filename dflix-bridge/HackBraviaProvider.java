package es.local.netflix.tv;

import android.app.PendingIntent;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.util.AtomicFile;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Read-only, opt-in bridge. DFlix keeps its PC token inside its own process. */
public final class HackBraviaProvider extends ContentProvider {
    static final String SHARE="hackbravia.share";
    static final String SECRET="hackbravia.secret";
    static final String PLAY="es.local.netflix.tv.HACKBRAVIA_PLAY";
    static final String CONFIG="es.local.netflix.tv.HACKBRAVIA_CONFIG";
    static final String[] COLUMNS={"media_id","title","subtitle","kind","image","position","duration","last_played","percent"};
    private final Map<String,Snapshot> cache=new HashMap<>();
    private static final class Snapshot {
        final long at; final JSONObject data; final String server;
        Snapshot(JSONObject data,String server){this.data=data;this.server=server;at=android.os.SystemClock.elapsedRealtime();}
    }
    @Override public boolean onCreate(){return true;}
    private Context ctx(){return Objects.requireNonNull(getContext());}
    private SharedPreferences prefs(){return ctx().getSharedPreferences("receiver",Context.MODE_PRIVATE);}
    private void caller(){if(!"com.hackbravia.home".equals(getCallingPackage()))throw new SecurityException("Only HackBravia");}
    private boolean enabled(){return prefs().getBoolean(SHARE,false);}
    private void authorized(){caller();if(!enabled())throw new SecurityException("Sharing not enabled by owner");}
    private String base(){return prefs().getString("server","");}
    private String progressServer(){return prefs().getString("progressServer",base());}
    private byte[] get(String path,int limit) throws Exception {
        String server=base(),token=prefs().getString("token","");
        if(token.isEmpty())throw new IOException("PC not paired");
        Uri u=Uri.parse(server);
        if(!"http".equals(u.getScheme())||u.getHost()==null||!u.getHost().matches("[0-9.]+")||u.getUserInfo()!=null||u.getQuery()!=null||u.getFragment()!=null)throw new IOException("Invalid PC address");
        String[] parts=u.getHost().split("\\.");if(parts.length!=4)throw new IOException("Invalid PC address");
        int[] ip=new int[4];for(int i=0;i<4;i++){ip[i]=Integer.parseInt(parts[i]);if(ip[i]<0||ip[i]>255)throw new IOException("Invalid PC address");}
        if(!(ip[0]==10||(ip[0]==192&&ip[1]==168)||(ip[0]==172&&ip[1]>=16&&ip[1]<=31)))throw new IOException("PC must be on local network");
        HttpURLConnection c=(HttpURLConnection)new URL(server+path).openConnection();
        c.setRequestProperty("Authorization","Bearer "+token);c.setConnectTimeout(2500);c.setReadTimeout(4500);c.setInstanceFollowRedirects(false);
        try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){if(out.size()+n>limit)throw new IOException("Response too large");out.write(buf,0,n);}return out.toByteArray();
        }finally{c.disconnect();}
    }
    private synchronized Snapshot snapshot(String section)throws Exception{
        Snapshot old=cache.get(section);String server=base();
        if(old!=null&&old.server.equals(server)&&android.os.SystemClock.elapsedRealtime()-old.at<45000)return old;
        JSONObject data=new JSONObject(new String(get("/api/browse?section="+section+"&search=&sort=0",16*1024*1024),StandardCharsets.UTF_8));
        if(data.getInt("schema")!=1)throw new IOException("Unsupported catalogue schema");
        Snapshot now=new Snapshot(data,server);cache.put(section,now);return now;
    }
    static synchronized void record(Context context,String server,String id,String title,long position,long duration,boolean completed){
        SharedPreferences p=context.getSharedPreferences("receiver",Context.MODE_PRIVATE);
        if(!p.getBoolean(SHARE,false)||id.isEmpty()||title.isEmpty()||"Tu película".equals(title))return;
        try{
            JSONObject all=new JSONObject(p.getString("hackbravia.history","{}"));String key=server+"\n"+id;
            if(completed)all.remove(key);
            else if(position>0)all.put(key,new JSONObject().put("id",id).put("server",server).put("title",title).put("position",position).put("duration",duration).put("at",System.currentTimeMillis()));
            List<String> keys=new ArrayList<>();Iterator<String> it=all.keys();while(it.hasNext())keys.add(it.next());
            keys.sort((a,b)->Long.compare(all.optJSONObject(b).optLong("at"),all.optJSONObject(a).optLong("at")));
            for(int j=64;j<keys.size();j++)all.remove(keys.get(j));
            p.edit().putString("hackbravia.history",all.toString()).apply();
        }catch(Exception ignored){}
    }
    private List<JSONObject> localHistory(){
        List<JSONObject> result=new ArrayList<>();try{
            JSONObject all=new JSONObject(prefs().getString("hackbravia.history","{}"));Iterator<String> it=all.keys();while(it.hasNext()){JSONObject n=all.optJSONObject(it.next());if(n!=null&&progressServer().equals(n.optString("server")))result.add(n);}
            result.sort((a,b)->Long.compare(b.optLong("at"),a.optLong("at")));
        }catch(Exception ignored){}return result;
    }
    private void addLocal(MatrixCursor out,Set<String> seen,List<JSONObject> history,JSONArray nodes){
        for(JSONObject n:history){
            if(out.getCount()>=32) break;
            String id=n.optString("id"),title=n.optString("title");
            if(id.isEmpty()||title.isEmpty()||!seen.add(id)) continue;
            JSONObject item=matchingNode(nodes,id);
            out.addRow(new Object[]{id,title,item==null?"":str(item,"subtitle"),item==null?"":str(item,"kind"),
                item==null?"":poster(item),n.optLong("position",-1),n.optLong("duration",-1),n.optLong("at",0),-1.0});
        }
    }
    private String poster(JSONObject node){
        String key=str(node,"posterKey");
        return key.matches("[a-fA-F0-9]{64}")?"content://"+ctx().getPackageName()+".hackbravia/poster/"+key:"";
    }
    private static String str(JSONObject obj,String key){return obj.isNull(key)?"":obj.optString(key,"");}
    private static JSONObject matchingNode(JSONArray nodes,String mediaId){
        JSONObject file=null;
        for(int i=0;i<nodes.length();i++){
            JSONObject n=nodes.optJSONObject(i);
            if(n==null||!mediaId.equals(str(n,"mediaId")))continue;
            if("title".equals(n.optString("kind")))return n;
            if("file".equals(n.optString("kind")))file=n;
        }
        return file;
    }
    @Override public Cursor query(Uri uri,String[] projection,String selection,String[] args,String sort){
        authorized();String route=uri.getLastPathSegment();boolean recent="recent".equals(route);
        if(!recent&&!"catalogue".equals(route))throw new IllegalArgumentException("Unknown route");
        MatrixCursor out=new MatrixCursor(COLUMNS);Set<String> seen=new HashSet<>();List<JSONObject> localRows=recent?localHistory():Collections.emptyList();
        try {
            Snapshot s=snapshot(recent?"continue":"all");JSONArray nodes=s.data.getJSONArray("nodes"),roots=s.data.getJSONArray("roots");
            Map<String,JSONObject> byId=new HashMap<>();for(int i=0;i<nodes.length();i++){JSONObject n=nodes.getJSONObject(i);byId.put(n.getString("id"),n);}
            Map<String,JSONObject> localById=new HashMap<>();for(JSONObject n:localHistory())localById.put(n.optString("id"),n);
            for(int i=0;i<roots.length()&&out.getCount()<32;i++){
                JSONObject n=byId.get(roots.getString(i));if(n==null)continue;String id=str(n,"mediaId"),title=str(n,"title");
                if(id.isEmpty()||title.isEmpty()||!n.optBoolean("available")||seen.contains(id))continue;
                JSONObject local=localById.get(id);
                long pos=n.optLong("resumeMilliseconds",-1),duration=-1,last=0;
                if(local!=null){
                    last=local.optLong("at",0);duration=local.optLong("duration",-1);
                    if(recent)pos=local.optLong("position",pos);
                }
                if(recent&&n.optBoolean("watched")){seen.add(id);continue;}
                seen.add(id);
                String subtitle=str(n,"subtitle");JSONObject leaf=matchingNode(nodes,id);
                if(leaf!=null&&leaf!=n&&!str(leaf,"title").equals(title)&&!str(leaf,"title").isEmpty())subtitle=str(leaf,"title");
                String image=poster(n);
                if(image.isEmpty()&&leaf!=null)image=poster(leaf);
                double percent=recent&&local!=null?-1:n.optDouble("progressPercent",-1);
                out.addRow(new Object[]{id,title,subtitle,str(n,"kind"),image,pos,duration,last,percent});
            }
            if(recent&&out.getCount()<32&&localRows.stream().anyMatch(row->!seen.contains(row.optString("id")))){
                JSONArray catalogue=nodes;
                try{catalogue=snapshot("all").data.getJSONArray("nodes");}catch(Exception ignored){}
                addLocal(out,seen,localRows,catalogue);
            }
            return out;
        }catch(Exception e){if(recent&&!localRows.isEmpty()){addLocal(out,seen,localRows,new JSONArray());return out;}out.close();throw new IllegalStateException("DFlix catalogue not available");}
    }
    @Override public Bundle call(String method,String arg,Bundle extras){
        caller();Bundle out=new Bundle();
        if("status".equals(method)){out.putBoolean("enabled",enabled());out.putBoolean("paired",!prefs().getString("token","").isEmpty());return out;}
        authorized();if(!"play".equals(method)||arg==null||arg.isEmpty()||arg.length()>400)throw new IllegalArgumentException("Invalid request");
        boolean known=false; synchronized(this){for(Snapshot s:cache.values()){if(!s.server.equals(base()))continue;JSONArray nodes=s.data.optJSONArray("nodes");if(nodes==null)continue;for(int i=0;i<nodes.length();i++){JSONObject n=nodes.optJSONObject(i);if(n!=null&&arg.equals(str(n,"mediaId"))&&n.optBoolean("available")){known=true;break;}}}}
        if(!known)for(JSONObject n:localHistory())if(arg.equals(n.optString("id"))){known=true;break;}
        if(!known)throw new IllegalArgumentException("Title not in shared catalogue; refresh first");
        String secret=prefs().getString(SECRET,"");if(secret.isEmpty())throw new SecurityException("Sharing not initialized");
        Intent intent=new Intent(ctx(),MainActivity.class).setAction(PLAY).setData(Uri.parse("dflix-hackbravia://play/"+Uri.encode(arg))).putExtra("hackbravia.secret",secret).putExtra("hackbravia.mediaId",arg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        out.putParcelable("intent",PendingIntent.getActivity(ctx(),0,intent,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT));return out;
    }
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{
        authorized();String key=uri.getLastPathSegment();if(!"r".equals(mode)||uri.getPathSegments().size()!=2||!"poster".equals(uri.getPathSegments().get(0))||key==null||!key.matches("[a-fA-F0-9]{64}"))throw new FileNotFoundException();
        try{
            File dir=new File(ctx().getCacheDir(),"hackbravia-posters");dir.mkdirs();File file=new File(dir,key+".img");
            synchronized(this){if(!file.isFile()){
                byte[] bytes=get("/api/browse/poster/"+key,8*1024*1024);AtomicFile atomic=new AtomicFile(file);FileOutputStream stream=atomic.startWrite();try{stream.write(bytes);atomic.finishWrite(stream);}catch(Exception e){atomic.failWrite(stream);throw e;}
            }file.setLastModified(System.currentTimeMillis());File[] files=dir.listFiles();if(files!=null){Arrays.sort(files,Comparator.comparingLong(File::lastModified).reversed());long total=0;for(File f:files){total+=f.length();if(total>40L*1024*1024&&!f.equals(file))f.delete();}}}
            return ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY);
        }catch(Exception e){throw new FileNotFoundException("Poster unavailable");}
    }
    @Override public String getType(Uri uri){return "vnd.android.cursor.dir/vnd.dflix.hackbravia";}
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
    @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
}
