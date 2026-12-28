package tw.ride;
import android.webkit.*;
public class Main extends android.app.Activity {
 public void onCreate(android.os.Bundle state){
 super.onCreate(state);
 WebView w=new WebView(this);
 android.widget.FrameLayout frame=new android.widget.FrameLayout(this);
 frame.addView(w);
 frame.setBackgroundColor(0xff172128);
 frame.setOnApplyWindowInsetsListener((v,i)->{v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());return i;});
 setContentView(frame);
 w.getSettings().setJavaScriptEnabled(true);
 w.getSettings().setDomStorageEnabled(true);
 w.setWebViewClient(new WebViewClient(){
 public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest r){
 if("https".equals(r.getUrl().getScheme()))startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,r.getUrl()));
 return true;}
 });
 w.loadUrl("file:///android_asset/index.html");
 }
}
