package com.ashkanrafiee.balance;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import org.json.*;

public final class SheetsUpdateActivity extends Activity {
    private static final String REPO="smrkmaleki-lab/balance";
    private static final String RELEASES="https://github.com/"+REPO+"/releases";
    private static final String RAW="https://raw.githubusercontent.com/"+REPO+"/update-channel/";
    private static final String PACKAGE="com.ashkanrafiee.balance.sheets";
    static final String CERT="9c4502120865640da3232a2248107fb309bb275dc17b023f8ef0e9d5ab4c7677";
    private static final long MAX_APK=100L*1024*1024;
    private static final int INSTALL_PERMISSION=43;
    private TextView status;
    private Button action;
    private boolean running;
    private boolean awaitingPermission;
    private boolean installReady;
    private boolean resumed;
    private File verifiedFile;
    private volatile boolean destroyed;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        setTitle(R.string.sheets_update);
        LinearLayout form=new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        int p=(int)(24*getResources().getDisplayMetrics().density);
        form.setPadding(p,p,p,p);
        status=new TextView(this); status.setTextSize(17);
        status.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
        form.addView(status);
        action=new Button(this); action.setText(R.string.sheets_update);
        form.addView(action);
        Button website=new Button(this);website.setText(R.string.sheets_update_open_github);
        website.setOnClickListener(v->{try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(RELEASES+"/latest")));}catch(Exception e){status.setText(R.string.sheets_update_failed);}});
        form.addView(website);
        action.setOnClickListener(v->{if(installReady)install(); else check();});
        setContentView(form);
        check();
    }
    @Override protected void onResume(){super.onResume();resumed=true;}
    @Override protected void onPause(){resumed=false;super.onPause();}
    @Override protected void onDestroy(){destroyed=true;super.onDestroy();}
    static File updateFile(android.content.Context c){return new File(new File(c.getCacheDir(),"balance-update"),"Balance-Sheets.apk");}
    private void check(){
        if(running)return;
        running=true; installReady=false; action.setEnabled(false);status.setText(R.string.sheets_update_checking);
        new Thread(()->{
            File part=null;
            String stage="INSTALLED_SIGNATURE";
            try {
                PackageManager pm=getPackageManager();
                PackageInfo installed=pm.getPackageInfo(getPackageName(),signatureFlags());
                long current=version(installed);
                if(!PACKAGE.equals(installed.packageName)||!CERT.equals(cert(installed)))throw new SecurityException();
                stage="METADATA";
                UpdateInfo info=discover();
                if(info.versionCode<=current){finishStatus(R.string.sheets_update_current);return;}
                runOnUiThread(()->{if(!destroyed)status.setText(getString(R.string.sheets_update_downloading,info.versionName));});
                stage="DOWNLOAD";
                File target=updateFile(this);
                if(!target.getParentFile().isDirectory()&&!target.getParentFile().mkdirs())throw new IOException();
                part=File.createTempFile("update-",".apk",target.getParentFile());
                download(info,part);
                stage="APK_IDENTITY";
                verifyPackage(part,info.versionCode,current);
                stage="CACHE";
                java.nio.file.Files.move(part.toPath(),target.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                part=null;
                runOnUiThread(()->{
                    if(destroyed||isFinishing())return;
                    verifiedFile=target;installReady=true;running=false;
                    status.setText(getString(R.string.sheets_update_ready,info.versionName));
                    action.setText(R.string.sheets_update_install);action.setEnabled(true);
                    if(resumed)install();
                });
            }catch(Exception e){finishError(stage+": "+describe(e));}
            finally{if(part!=null)part.delete();}
        },"balance-updater").start();
    }
    private void finishStatus(int message){
        runOnUiThread(()->{if(destroyed||isFinishing())return;running=false;installReady=false;status.setText(message);action.setText(R.string.sheets_update);action.setEnabled(true);});
    }
    private void finishError(String detail){
        runOnUiThread(()->{if(destroyed||isFinishing())return;running=false;installReady=false;
            status.setText(getString(R.string.sheets_update_diagnostic,detail));
            action.setText(R.string.sheets_update);action.setEnabled(true);});
    }
    static final class UpdateInfo {
        final long versionCode;
        final String versionName,sha256,tag,preferred;
        UpdateInfo(JSONObject o,String source,String preferred)throws Exception{
            versionCode=o.getLong("versionCode");versionName=o.getString("versionName");sha256=o.getString("sha256");
            tag=o.optString("tag",source);
            this.preferred=preferred;
            if(!PACKAGE.equals(o.getString("packageName"))||!CERT.equals(o.getString("certificateSha256"))||
                !sha256.matches("[0-9a-f]{64}")||!versionName.matches("[A-Za-z0-9.\\-]{1,60}")||
                versionCode<=0||(!tag.isEmpty()&&!tag.matches("sheets-[0-9a-f]{12}"))||
                (!source.isEmpty()&&!tag.equals(source)))throw new SecurityException();
        }
    }
    private static UpdateInfo discover()throws Exception{
        java.util.ArrayList<String> failures=new java.util.ArrayList<>();
        // Prefer the public release URL: no REST API quota. The repository branch is a
        // separate GitHub-hosted path if the release-assets CDN is unavailable.
        for(int route=0;route<3;route++){
            try{
                if(route==0)return new UpdateInfo(json(new URL(RELEASES+"/latest/download/update.json")),"",RELEASES+"/latest/download/Balance-Sheets.apk");
                if(route==1)return new UpdateInfo(json(new URL(RAW+"update.json")),"",RAW+"Balance-Sheets.apk");
                JSONObject release=json(new URL("https://api.github.com/repos/"+REPO+"/releases/latest"));
                if(release.optBoolean("draft")||release.optBoolean("prerelease"))throw new SecurityException();
                String tag=release.getString("tag_name");
                if(!tag.matches("sheets-[0-9a-f]{12}"))throw new SecurityException();
                return new UpdateInfo(json(new URL(asset(release,tag,"update.json"))),tag,asset(release,tag,"Balance-Sheets.apk"));
            }catch(Exception e){failures.add(new String[]{"release","channel","API"}[route]+"="+describe(e));}
        }
        throw new UpdateFailure(String.join("; ",failures));
    }
    private void download(UpdateInfo info,File part)throws Exception{
        java.util.LinkedHashSet<String> routes=new java.util.LinkedHashSet<>();
        if(info.preferred.startsWith(RAW))routes.add(info.preferred);
        if(!info.tag.isEmpty())routes.add(RELEASES+"/download/"+info.tag+"/Balance-Sheets.apk");
        routes.add(info.preferred);routes.add(RAW+"Balance-Sheets.apk");
        java.util.ArrayList<String> failures=new java.util.ArrayList<>();
        for(String route:routes){
            try{
                MessageDigest hash=MessageDigest.getInstance("SHA-256");
                try(InputStream in=open(new URL(route));OutputStream out=new FileOutputStream(part,false)){
                    byte[] buf=new byte[32768];long count=0;int n;
                    while((n=in.read(buf))!=-1){if(destroyed)throw new IOException();count+=n;if(count>MAX_APK)throw new UpdateFailure("SIZE_LIMIT");hash.update(buf,0,n);out.write(buf,0,n);}
                }
                if(!info.sha256.equals(hex(hash.digest())))throw new UpdateFailure("SHA256_MISMATCH");
                return;
            }catch(Exception e){failures.add((route.startsWith(RAW)?"channel":"release")+"="+describe(e));}
            if(destroyed)throw new IOException();
        }
        throw new UpdateFailure(String.join("; ",failures));
    }
    private static final class UpdateFailure extends IOException {
        UpdateFailure(String reason){super(reason);}
    }
    static String describe(Exception e){
        if(e instanceof UpdateFailure)return e.getMessage();
        if(e instanceof java.net.UnknownHostException)return "DNS";
        if(e instanceof java.net.SocketTimeoutException)return "TIMEOUT";
        if(e instanceof javax.net.ssl.SSLException)return "TLS";
        if(e instanceof java.net.ConnectException)return "CONNECT";
        if(e instanceof SecurityException)return "SECURITY_CHECK";
        if(e instanceof JSONException)return "INVALID_JSON";
        if(e instanceof IOException)return "IO";
        return e.getClass().getSimpleName();
    }
    private void verifyPackage(File file,long wanted,long current)throws Exception{
        PackageInfo archive=getPackageManager().getPackageArchiveInfo(file.getAbsolutePath(),signatureFlags());
        if(archive==null||!PACKAGE.equals(archive.packageName)||version(archive)!=wanted||wanted<=current||!CERT.equals(cert(archive)))throw new SecurityException();
    }
    private void install(){
        if(!installReady||verifiedFile==null||!verifiedFile.isFile())return;
        if(!getPackageManager().canRequestPackageInstalls()){
            awaitingPermission=true;
            status.setText(R.string.sheets_update_permission);
            try{startActivityForResult(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName())),INSTALL_PERMISSION);}
            catch(Exception e){awaitingPermission=false;status.setText(R.string.sheets_update_failed);}
            return;
        }
        try{
            PackageInfo installed=getPackageManager().getPackageInfo(getPackageName(),signatureFlags());
            PackageInfo archive=getPackageManager().getPackageArchiveInfo(verifiedFile.getAbsolutePath(),signatureFlags());
            if(archive==null)throw new SecurityException();
            verifyPackage(verifiedFile,version(archive),version(installed));
            Uri uri=Uri.parse("content://"+getPackageName()+".updates/apk");
            Intent intent=new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri,"application/vnd.android.package-archive");
            intent.setClipData(ClipData.newRawUri("Balance Sheets update",uri));
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(intent);
        }catch(Exception e){status.setText(getString(R.string.sheets_update_diagnostic,"INSTALL: "+describe(e)));}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==INSTALL_PERMISSION&&awaitingPermission){
            awaitingPermission=false;
            if(getPackageManager().canRequestPackageInstalls())install();
            else status.setText(R.string.sheets_update_permission);
        }
    }
    private static int signatureFlags(){return Build.VERSION.SDK_INT>=28?(PackageManager.GET_SIGNING_CERTIFICATES|PackageManager.GET_SIGNATURES):PackageManager.GET_SIGNATURES;}
    private static long version(PackageInfo i){return Build.VERSION.SDK_INT>=28?i.getLongVersionCode():i.versionCode;}
    private static String cert(PackageInfo i)throws Exception{
        Signature[] sig=Build.VERSION.SDK_INT>=28&&i.signingInfo!=null?i.signingInfo.getApkContentsSigners():i.signatures;
        if(sig==null||sig.length!=1)throw new SecurityException();
        return hex(MessageDigest.getInstance("SHA-256").digest(sig[0].toByteArray()));
    }
    private static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte v:b)s.append(String.format(Locale.ROOT,"%02x",v&255));return s.toString();}
    static String asset(JSONObject release,String tag,String name)throws Exception{
        JSONArray assets=release.getJSONArray("assets");
        String expected="https://github.com/"+REPO+"/releases/download/"+tag+"/"+name;
        for(int i=0;i<assets.length();i++){
            JSONObject a=assets.getJSONObject(i);
            if(name.equals(a.optString("name"))&&expected.equals(a.optString("browser_download_url")))return expected;
        }
        throw new IOException("Asset omitted");
    }
    static boolean allowed(URL u){
        String h=u.getHost();
        return "https".equals(u.getProtocol())&&u.getUserInfo()==null&&(u.getPort()==-1||u.getPort()==443)&&
            ("github.com".equals(h)||"api.github.com".equals(h)||"release-assets.githubusercontent.com".equals(h)||"objects.githubusercontent.com".equals(h)||"github-releases.githubusercontent.com".equals(h)||"raw.githubusercontent.com".equals(h));
    }
    private static InputStream open(URL u)throws Exception{
        for(int redirects=0;redirects<6;redirects++){
            if(!allowed(u))throw new UpdateFailure("UNTRUSTED_REDIRECT");
            HttpURLConnection c=(HttpURLConnection)u.openConnection();
            c.setInstanceFollowRedirects(false);c.setConnectTimeout(15000);c.setReadTimeout(30000);
            c.setRequestProperty("User-Agent","Balance-Sheets-Updater");
            c.setRequestProperty("Cache-Control","no-cache");
            c.setRequestProperty("Accept","*/*");
            int code=c.getResponseCode();
            if(code==301||code==302||code==303||code==307||code==308){
                String next=c.getHeaderField("Location");c.disconnect();
                if(next==null)throw new IOException();u=new URL(u,next);continue;
            }
            if(code!=200){c.disconnect();throw new UpdateFailure("HTTP_"+code+"@"+u.getHost());}
            return new FilterInputStream(c.getInputStream()){@Override public void close()throws IOException{try{super.close();}finally{c.disconnect();}}};
        }
        throw new UpdateFailure("REDIRECT_LIMIT");
    }
    private static JSONObject json(URL url)throws Exception{
        try(InputStream in=open(url);ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buf=new byte[4096];int n;while((n=in.read(buf))!=-1){if(out.size()+n>1024*1024)throw new IOException();out.write(buf,0,n);}
            return new JSONObject(new String(out.toByteArray(),StandardCharsets.UTF_8));
        }
    }
}
