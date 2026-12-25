package com.lyra.os;
import android.content.Context;
import android.content.Intent;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
class BridgeAgentExt {
    static String err(String m){try{return new JSONObject().put("ok",false).put("error",m).toString();}catch(Exception e){return "{}";}}
    private static File notesDir(Context ctx){
        File d=new File(ctx.getFilesDir(),"notes");
        if(!d.exists())d.mkdirs();
        return d;
    }
    private static String safeName(String n){
        return(n==null?"":n).replaceAll("[/\\:*?\"<>|]","_").trim();
    }
    static String noteWrite(Context ctx,JSONObject a){
        String n=safeName(a.optString("name","untitled"));
        if(n.isEmpty())return err("name empty");
        try{
            FileOutputStream os=new FileOutputStream(new File(notesDir(ctx),n+".md"));
            os.write(a.optString("content","").getBytes(StandardCharsets.UTF_8));
            os.close();
            return "saved note "+n;
        }catch(Throwable x){return err("write fail: "+x.getMessage());}}
    static String noteList(Context ctx,JSONObject a){
        File[] fs=notesDir(ctx).listFiles();
        StringBuilder sb=new StringBuilder();
        int n=0;
        if(fs!=null)for(File f:fs){
            if(f.getName().endsWith(".md")){sb.append("- ").append(f.getName(),0,f.getName().length()-3).append((char)10);n++;}
        }
        return n==0?"(no notes)":sb.toString();
    }
    static String noteRead(Context ctx,JSONObject a){
        String n=safeName(a.optString("name",""));
        try{
            File f=new File(notesDir(ctx),n+".md");
            if(!f.exists())return "(no such note: "+n+")";
            BufferedReader r=new BufferedReader(new InputStreamReader(new FileInputStream(f),StandardCharsets.UTF_8));
            StringBuilder sb=new StringBuilder();
            String l;
            while((l=r.readLine())!=null)sb.append(l).append((char)10);
            r.close();
            return sb.length()==0?"(empty)":sb.toString();
        }catch(Throwable x){return err("read fail: "+x.getMessage());}}
    static String noteDelete(Context ctx,JSONObject a){
        String n=safeName(a.optString("name",""));
        return new File(notesDir(ctx),n+".md").delete()?"deleted "+n:"(no such note)";
    }
    static String browserOpen(Context ctx,JSONObject a){
        String u=a.optString("url","");
        if(!(u.startsWith("http://")||u.startsWith("https://")))return err("need http(s) url");
        try{
            Intent it=new Intent(ctx,BrowserWindow.class);
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            it.putExtra("url",u);
            ctx.startActivity(it);
            return "browser window opened";
        }catch(Throwable x){return err("open fail: "+x.getMessage());}}
    static String browserEval(JSONObject a){
        return BrowserWindow.eval(a.optString("js",""),a.optInt("wait",1200));
    }
    static String browserRead(JSONObject a){
        return BrowserWindow.eval("(function(){var t=document.body?document.body.innerText:'';return t.slice(0,4000);})()",600);
    }
    static String browserClose(JSONObject a){
        BrowserWindow.close();
        return "browser closed";
    }

    // 定时通知（Zorv ScheduleTaskTool 简化版：App 存活期间有效）
    static String schedNotify(Context ctx, JSONObject a){
        int sec=Math.max(5,Math.min(86400,a.optInt("delay",60)));
        String title=a.optString("title","Lyra 提醒");
        String body=a.optString("body","");
        try{
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(()->{
                try{
                    android.app.NotificationManager nm=(android.app.NotificationManager)ctx.getSystemService(Context.NOTIFICATION_SERVICE);
                    if(android.os.Build.VERSION.SDK_INT>=26){nm.createNotificationChannel(new android.app.NotificationChannel("lyra_sched","定时提醒",android.app.NotificationManager.IMPORTANCE_HIGH));}
                    android.app.Notification.Builder b=new android.app.Notification.Builder(ctx,"lyra_sched").setContentTitle(title).setContentText(body).setSmallIcon(android.R.drawable.ic_dialog_info).setAutoCancel(true);
                    nm.notify((int)(System.currentTimeMillis()/1000),b.build());
                }catch(Throwable x){}
            },sec*1000L);
            return "定时已设："+sec+" 秒后提醒（App 需保持运行）";
        }catch(Throwable x){return err("sched fail: "+x.getMessage());}
    }
}
