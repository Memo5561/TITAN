package com.titan.fitness;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.graphics.Color;
import android.view.View;
import android.view.WindowInsets;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;
import java.io.ByteArrayInputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public final class MainActivity extends Activity {
    private static final String ORIGIN = "https://titan.local/";
    private static final int PICK = 10, EXPORT = 11;
    private WebView web;
    private ValueCallback<Uri[]> chooser;
    private String pendingBackup;
    private static final String READ_STEPS = "android.permission.health.READ_STEPS";
    private static final int HEALTH = 21, CAMERA = 22;
    private String pendingHealthDate;
    private android.webkit.PermissionRequest pendingCamera;
    private boolean destroyed;
    private boolean resumed;
    private void message(String text) { if (!destroyed) Toast.makeText(this,text,Toast.LENGTH_SHORT).show(); }
    private void stopCameraRequest() { if (pendingCamera != null) { pendingCamera.deny(); pendingCamera = null; } }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        web = new WebView(this);
        web.setBackgroundColor(Color.rgb(20,21,19));
        setContentView(web);
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            web.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                android.graphics.Insets ime = insets.getInsets(WindowInsets.Type.ime());
                view.setPadding(bars.left,bars.top,bars.right,Math.max(bars.bottom,ime.bottom));
                return insets;
            });
        }
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setAllowFileAccess(false);
        web.getSettings().setAllowContentAccess(true);
        web.getSettings().setMixedContentMode(android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        web.getSettings().setJavaScriptCanOpenWindowsAutomatically(false);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return !r.getUrl().toString().equals(ORIGIN); }
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                try {
                    if (r.getUrl().toString().equals(ORIGIN)) return new WebResourceResponse("text/html","UTF-8",getAssets().open("index.html"));
                } catch (Exception ignored) { }
                return new WebResourceResponse("text/plain","UTF-8",new ByteArrayInputStream(new byte[0]));
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onPermissionRequest(android.webkit.PermissionRequest req) {
                runOnUiThread(() -> {
                    Uri origin = req.getOrigin();
                    if (destroyed || !resumed || !"https".equals(origin.getScheme()) || !"titan.local".equals(origin.getHost()) || req.getResources().length != 1 || !android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(req.getResources()[0])) { req.deny(); return; }
                    stopCameraRequest();
                    if (checkSelfPermission(android.Manifest.permission.CAMERA)==android.content.pm.PackageManager.PERMISSION_GRANTED) req.grant(new String[]{android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE});
                    else { pendingCamera=req;requestPermissions(new String[]{android.Manifest.permission.CAMERA},CAMERA); }
                });
            }
            @Override public void onPermissionRequestCanceled(android.webkit.PermissionRequest req) { if (pendingCamera==req) pendingCamera=null; }
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (chooser != null) chooser.onReceiveValue(null);
                chooser = callback;
                try { startActivityForResult(params.createIntent(),PICK); } catch (Exception e) { chooser.onReceiveValue(null); chooser=null; }
                return true;
            }
            @Override public boolean onJsConfirm(WebView v,String url,String message,android.webkit.JsResult result) {
                new AlertDialog.Builder(MainActivity.this).setMessage(message).setPositiveButton("Bestätigen",(d,w)->result.confirm()).setNegativeButton("Abbrechen",(d,w)->result.cancel()).setOnCancelListener(d->result.cancel()).show();return true;
            }
        });
        web.addJavascriptInterface(new BackupBridge(),"AndroidBridge");
        web.loadUrl(ORIGIN);
    }
    private final class BackupBridge {
        @JavascriptInterface public void readSteps(String date) {
            if (date==null || !date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) return;
            runOnUiThread(()->{
                if (destroyed || !resumed) return;
                if (android.os.Build.VERSION.SDK_INT<34) { message("Health Connect benötigt Android 14 oder neuer"); return; }
                if (checkSelfPermission(READ_STEPS)!=android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    pendingHealthDate=date;requestPermissions(new String[]{READ_STEPS},HEALTH);
                } else aggregateSteps(date);
            });
        }
        @JavascriptInterface public void exportBackup(String data) {
            if(data==null || data.length()>15_000_000) return;
            runOnUiThread(()->{
                pendingBackup=data;
                Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json");
                i.putExtra(Intent.EXTRA_TITLE,"titan-backup.json");
                try { startActivityForResult(i,EXPORT); } catch(Exception e) { pendingBackup=null;Toast.makeText(MainActivity.this,"Export nicht verfügbar",Toast.LENGTH_SHORT).show(); }
            });
        }
    }
    @android.annotation.TargetApi(34)
    private void aggregateSteps(String date) {
        try {
            java.time.LocalDate d=java.time.LocalDate.parse(date);
            if(d.isAfter(java.time.LocalDate.now())) {message("Kein zukünftiges Datum");return;}
            java.time.ZoneId zone=java.time.ZoneId.systemDefault();
            android.health.connect.HealthConnectManager manager=getSystemService(android.health.connect.HealthConnectManager.class);
            if(manager==null){message("Health Connect nicht verfügbar");return;}
            android.health.connect.TimeInstantRangeFilter range=new android.health.connect.TimeInstantRangeFilter.Builder().setStartTime(d.atStartOfDay(zone).toInstant()).setEndTime(d.plusDays(1).atStartOfDay(zone).toInstant()).build();
            android.health.connect.AggregateRecordsRequest<Long> request=new android.health.connect.AggregateRecordsRequest.Builder<Long>(range).addAggregationType(android.health.connect.datatypes.StepsRecord.STEPS_COUNT_TOTAL).build();
            manager.aggregate(request,getMainExecutor(),new android.os.OutcomeReceiver<android.health.connect.AggregateRecordsResponse<Long>,android.health.connect.HealthConnectException>(){
                @Override public void onResult(android.health.connect.AggregateRecordsResponse<Long> result){
                    if(destroyed)return;
                    Long total=result.get(android.health.connect.datatypes.StepsRecord.STEPS_COUNT_TOTAL);
                    if(total==null){message("Keine Schrittdaten für diesen Tag");return;}
                    if(total<0||total>200000){message("Schrittwert außerhalb des unterstützten Bereichs");return;}
                    web.evaluateJavascript("v9nativeSteps('"+d+"',"+total+")",null);
                }
                @Override public void onError(android.health.connect.HealthConnectException e){message("Health Connect konnte die Daten nicht lesen");}
            });
        } catch(Exception e){message("Schrittimport nicht verfügbar");}
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results){
        super.onRequestPermissionsResult(code,permissions,results);
        boolean granted=results.length>0&&results[0]==android.content.pm.PackageManager.PERMISSION_GRANTED;
        if(code==HEALTH){String date=pendingHealthDate;pendingHealthDate=null;if(granted&&date!=null&&android.os.Build.VERSION.SDK_INT>=34)aggregateSteps(date);else message("Schrittberechtigung nicht erteilt");}
        if(code==CAMERA&&pendingCamera!=null){android.webkit.PermissionRequest req=pendingCamera;pendingCamera=null;if(granted&&!destroyed)req.grant(new String[]{android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE});else req.deny();}
    }
    @Override protected void onResume(){super.onResume();resumed=true;}
    @Override protected void onPause(){resumed=false;if(web!=null&&pendingCamera==null)web.evaluateJavascript("if(typeof v9cameraOff==='function')v9cameraOff()",null);super.onPause();}
    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data) {
        super.onActivityResult(requestCode,resultCode,data);
        if(requestCode==PICK && chooser!=null) { chooser.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode,data));chooser=null; }
        if(requestCode==EXPORT) {
            if(resultCode==RESULT_OK && data!=null && data.getData()!=null && pendingBackup!=null) {
                try(OutputStream stream=getContentResolver().openOutputStream(data.getData())) {
                    if(stream==null) throw new Exception();stream.write(pendingBackup.getBytes(StandardCharsets.UTF_8));
                    Toast.makeText(this,"Backup gespeichert",Toast.LENGTH_SHORT).show();
                } catch(Exception e) {Toast.makeText(this,"Export fehlgeschlagen",Toast.LENGTH_SHORT).show();}
            }
            pendingBackup=null;
        }
    }
    @Override public void onBackPressed(){web.evaluateJavascript("if(typeof obOpen!=='undefined'&&obOpen){obBack();true}else if(modalOpen){closeModal();true}else if(page!=='home'){go('home');true}else{false}", value->{if("false".equals(value))super.onBackPressed();});}
    @Override protected void onDestroy(){destroyed=true;stopCameraRequest();if(chooser!=null)chooser.onReceiveValue(null);if(web!=null){web.removeJavascriptInterface("AndroidBridge");web.destroy();}super.onDestroy();}
}
