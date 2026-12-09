package hu.lemezkatalogus.viewer;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.UiModeManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.Configuration;
import android.view.inputmethod.InputMethodManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputConnectionWrapper;
import android.view.KeyEvent;
import android.view.Window;
import android.view.WindowManager;
import android.text.InputType;
import android.widget.EditText;
import android.widget.FrameLayout;
import org.json.JSONObject;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.*;
import android.widget.Toast;
import java.io.*;
import java.util.*;

public class MainActivity extends Activity {
    private static final String PAGE = "https://appassets.androidplatform.net/index.html";
    private static final int PICK = 792;
    private WebView web;
    private ValueCallback<Uri[]> pending;
    private boolean tv;
    private int keyboardRequest;
    private AlertDialog tvSearchDialog;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        tv = ((UiModeManager)getSystemService(UI_MODE_SERVICE)).getCurrentModeType() == Configuration.UI_MODE_TYPE_TELEVISION;
        web = new WebView(this) {
            @Override public InputConnection onCreateInputConnection(EditorInfo attrs) {
                InputConnection connection=super.onCreateInputConnection(attrs);
                if(connection==null || attrs.inputType==0) return connection;
                // The only text editors in the bundled page are search and table filter.
                return new InputConnectionWrapper(connection,false) {
                    @Override public boolean performEditorAction(int action) {
                        if(action==EditorInfo.IME_ACTION_SEARCH || action==EditorInfo.IME_ACTION_DONE
                            || action==EditorInfo.IME_ACTION_GO || action==EditorInfo.IME_ACTION_UNSPECIFIED) {
                            finishComposingText();
                            MainActivity.this.runOnUiThread(() -> {
                                final int request=keyboardRequest;
                                web.postDelayed(() -> {
                                    if(request==keyboardRequest && !isFinishing() && !isDestroyed() && web.hasWindowFocus()) {
                                        web.evaluateJavascript("typeof window.catalogFinishSearch==='function' && window.catalogFinishSearch()",null);
                                    }
                                }, 60);
                            });
                            return true;
                        }
                        return super.performEditorAction(action);
                    }
                };
            }
        };
        setContentView(web);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(true);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        web.setFocusable(true); web.setFocusableInTouchMode(true);
        // Only the bundled, offline page can load here. The bridge exposes only an IME request.
        web.addJavascriptInterface(new KeyboardBridge(), "CatalogKeyboard");
        web.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if ("https".equals(uri.getScheme()) &&
                    "appassets.androidplatform.net".equals(uri.getHost()) &&
                    "/index.html".equals(uri.getPath()) &&
                    "GET".equals(request.getMethod())) {
                    try { return new WebResourceResponse("text/html","UTF-8",getAssets().open("index.html")); }
                    catch (IOException ex) { return denied(); }
                }
                // No external network resources. Content URIs are handled by the platform file chooser.
                return "content".equals(uri.getScheme()) ? null : denied();
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri u=request.getUrl();
                return !("https".equals(u.getScheme()) &&
                         "appassets.androidplatform.net".equals(u.getHost()) &&
                         "/index.html".equals(u.getPath()));
            }
        });
        web.setWebChromeClient(new WebChromeClient(){
            @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params){
                finishPick(null); pending=callback;
                if(tv){
                    new AlertDialog.Builder(MainActivity.this)
                        .setTitle("Adatbázis helye")
                        .setItems(new String[]{"Rendszer fájlválasztó / USB","Alkalmazás helyi mappája"},(d,i)->{if(i==0)openSystem();else openLocal();})
                        .setOnCancelListener(d->finishPick(null)).show();
                } else openSystem();
                return true;
            }
        });
        web.requestFocus();
        web.loadUrl(PAGE+(tv?"?tv=1":"?tv=0"));
    }

    public final class KeyboardBridge {
        @JavascriptInterface public void editTvSearch(String field,String value,boolean dark) {
            if(!tv || (!"q".equals(field) && !"tq".equals(field))) return;
            runOnUiThread(() -> openTvSearch(field,value,dark));
        }
        @JavascriptInterface public void show() {
            runOnUiThread(() -> {
                if(isFinishing() || isDestroyed() || !web.hasWindowFocus()) return;
                final int request=++keyboardRequest;
                web.requestFocus();
                // Wait for Chromium to connect the focused HTML editor to Android's IME.
                web.postDelayed(() -> {
                    if(request!=keyboardRequest || isFinishing() || isDestroyed() || !web.hasWindowFocus()) return;
                    web.evaluateJavascript(
                        "document.activeElement && (document.activeElement.id==='q' || document.activeElement.id==='tq')",
                        result -> {
                            if(request!=keyboardRequest || !"true".equals(result) || isFinishing() || isDestroyed() || !web.hasWindowFocus()) return;
                            InputMethodManager imm=(InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
                            if(imm!=null) imm.showSoftInput(web, InputMethodManager.SHOW_IMPLICIT);
                        });
                }, 100);
            });
        }
        @JavascriptInterface public void hide() {
            runOnUiThread(() -> {
                ++keyboardRequest;
                if(isFinishing() || isDestroyed()) return;
                InputMethodManager imm=(InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
                if(imm!=null) imm.hideSoftInputFromWindow(web.getWindowToken(),0);
            });
        }
    }

    // A native dialog owns the focus and its own input connection. No WebView keyboard
    // callbacks or DOM focus changes can interrupt typing in this dialog.
    private void openTvSearch(String field,String value,boolean dark) {
        if(isFinishing() || isDestroyed() || tvSearchDialog!=null) return;
        ++keyboardRequest;
        String title="q".equals(field)?"Keresés a fájlnevekben":"Szűrés a táblázatban";
        AlertDialog.Builder builder=new AlertDialog.Builder(this,dark
            ?android.R.style.Theme_Material_Dialog_Alert:android.R.style.Theme_Material_Light_Dialog_Alert);
        EditText editor=new EditText(builder.getContext());
        editor.setSingleLine(true);
        editor.setInputType(InputType.TYPE_CLASS_TEXT);
        editor.setImeOptions(EditorInfo.IME_ACTION_SEARCH|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        editor.setHint("Írd be a keresett szöveget");
        editor.setText(value==null?"":value);
        editor.setSelection(editor.length());
        editor.setFocusableInTouchMode(true);
        FrameLayout content=new FrameLayout(builder.getContext());
        int pad=Math.round(24*getResources().getDisplayMetrics().density);
        content.setPadding(pad,pad/2,pad,0);
        content.addView(editor,new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,FrameLayout.LayoutParams.WRAP_CONTENT));

        final String[] result={null}; // null means cancelled, an empty string is a valid search.
        AlertDialog d=builder.setTitle(title).setView(content)
            .setPositiveButton("Keresés",(dialog,which)->result[0]=editor.getText().toString())
            .setNegativeButton("Mégse",(dialog,which)->{})
            .create();
        tvSearchDialog=d;
        editor.setOnEditorActionListener((view,action,event)->{
            boolean enter=event!=null && (event.getKeyCode()==KeyEvent.KEYCODE_ENTER
                || event.getKeyCode()==KeyEvent.KEYCODE_NUMPAD_ENTER);
            if(enter && event.getAction()!=KeyEvent.ACTION_UP) return true;
            if(enter || action==EditorInfo.IME_ACTION_SEARCH || action==EditorInfo.IME_ACTION_DONE
                || action==EditorInfo.IME_ACTION_GO || (event==null && action==EditorInfo.IME_ACTION_UNSPECIFIED)){
                result[0]=editor.getText().toString();
                InputMethodManager imm=(InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
                if(imm!=null)imm.hideSoftInputFromWindow(editor.getWindowToken(),0);
                d.dismiss();
                return true;
            }
            return false;
        });
        d.setOnDismissListener(dialog->{
            tvSearchDialog=null;
            if(isFinishing() || isDestroyed())return;
            final String text=result[0];
            web.post(()->{
                if(isFinishing() || isDestroyed())return;
                web.requestFocus();
                web.evaluateJavascript("window.catalogTvSearchResult && window.catalogTvSearchResult("
                    +JSONObject.quote(field)+","+JSONObject.quote(text==null?"":text)+","+(text!=null)+")",null);
            });
        });
        d.setOnShowListener(dialog->{
            editor.requestFocus();
            editor.postDelayed(()->{
                if(!d.isShowing() || !editor.hasFocus() || !editor.hasWindowFocus())return;
                InputMethodManager imm=(InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
                if(imm!=null)imm.showSoftInput(editor,InputMethodManager.SHOW_IMPLICIT);
            },150);
        });
        Window window=d.getWindow();
        if(window!=null){
            window.clearFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                |WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        d.show();
    }

    private WebResourceResponse denied(){
        return new WebResourceResponse("text/plain","UTF-8",403,"Forbidden",Collections.emptyMap(),
            new ByteArrayInputStream(new byte[0]));
    }
    private void finishPick(Uri uri){
        if(pending!=null){ValueCallback<Uri[]> cb=pending;pending=null;cb.onReceiveValue(uri==null?null:new Uri[]{uri});}
    }
    private void openSystem(){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE); i.setType("*/*");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {startActivityForResult(i,PICK);}
        catch(ActivityNotFoundException e){
            Intent alt=new Intent(Intent.ACTION_GET_CONTENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);
            alt.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try{startActivityForResult(alt,PICK);}
            catch(ActivityNotFoundException none){
                Toast.makeText(this,"A TV-n nincs rendszer fájlválasztó.",Toast.LENGTH_LONG).show();openLocal();
            }
        }
    }
    private void openLocal(){
        ArrayList<File> files=new ArrayList<>();
        for(File dir:getExternalFilesDirs(null)){
            if(dir==null)continue;
            File[] entries=dir.listFiles(f->f.isFile()&&f.getName().toLowerCase(Locale.ROOT).matches(".*\\.(asdb|db|sqlite|sqlite3)$"));
            if(entries!=null)Collections.addAll(files,entries);
        }
        files.sort(Comparator.comparing(File::getName,String.CASE_INSENSITIVE_ORDER));
        if(files.isEmpty()){
            File d=getExternalFilesDir(null);
            new AlertDialog.Builder(this).setTitle("Nincs helyi adatbázis")
                .setMessage("Másolj egy .asdb fájlt az alkalmazás saját mappájába, majd nyisd meg újra:\n"+(d==null?"A tárhely nem érhető el":d.getAbsolutePath()))
                .setPositiveButton("OK",(x,y)->finishPick(null)).setOnCancelListener(x->finishPick(null)).show();return;
        }
        String[] labels=new String[files.size()];
        for(int j=0;j<labels.length;j++)labels[j]=files.get(j).getName()+" ("+files.get(j).length()/1024+" KiB)";
        new AlertDialog.Builder(this).setTitle("Helyi katalógus").setItems(labels,(d,n)->{
            Uri uri=CatalogFileProvider.uriFor(this,files.get(n));finishPick(uri);
        }).setOnCancelListener(d->finishPick(null)).show();
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=PICK)return;
        Uri uri=result==RESULT_OK&&data!=null?data.getData():null;
        if(uri!=null&&!"content".equals(uri.getScheme()))uri=null;
        finishPick(uri);
    }
    @Override public void onBackPressed(){
        web.evaluateJavascript("typeof window.catalogBack==='function' && window.catalogBack()",r->{
            if(!"true".equals(r))super.onBackPressed();
        });
    }
    @Override protected void onDestroy(){
        if(tvSearchDialog!=null){tvSearchDialog.setOnDismissListener(null);tvSearchDialog.dismiss();tvSearchDialog=null;}
        finishPick(null);web.destroy();super.onDestroy();
    }
}
