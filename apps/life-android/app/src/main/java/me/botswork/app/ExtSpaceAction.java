package me.botswork.app;

import android.app.Activity;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.widget.Toast;

import org.json.JSONObject;

/**
 * Executes an approved external-app action inside Life's own space:
 * the same device WebView (persistent cookies/storage) the user
 * opens from My Space. This deliberately never uses the framework
 * generic browser, whose profile is a different login.
 */
public final class ExtSpaceAction {
    private final Activity activity;
    private final WebView webView;
    private final String appId;
    private final String actionId;
    private boolean started = false;
    private boolean reported = false;
    private volatile String lastUrl = "";

    public ExtSpaceAction(Activity activity, WebView webView, String appId, String actionId) {
        this.activity = activity;
        this.webView = webView;
        this.appId = appId == null ? "" : appId;
        this.actionId = actionId == null ? "" : actionId;
    }

    public void noteUrl(String url) { if (url != null) lastUrl = url; }

    public boolean active() { return appId.length() > 0 && actionId.length() > 0; }

    public void maybeRun(String url) {
        noteUrl(url);
        if (!active() || started || url == null) return;
        if (!hostMatches(url)) return;
        started = true;
        new Thread(new Runnable() {
            @Override public void run() { fetchAndInject(); }
        }, "ext-space-action").start();
    }

    private boolean hostMatches(String url) {
        try {
            String host = Uri.parse(url).getHost();
            if (host == null) return false;
            if ("telegram".equals(appId)) return host.endsWith("telegram.org");
            if ("whatsapp".equals(appId)) return host.endsWith("whatsapp.com");
            if ("douyin".equals(appId)) return host.endsWith("douyin.com");
            if ("tiktok".equals(appId)) return host.endsWith("tiktok.com");
            if ("instagram".equals(appId)) return host.endsWith("instagram.com");
            if ("facebook".equals(appId)) return host.endsWith("facebook.com");
            if ("wechat".equals(appId)) return host.endsWith("qq.com");
            if ("qq".equals(appId)) return host.endsWith("qq.com");
            return false;
        } catch (Exception e) { return false; }
    }

    private void fetchAndInject() {
        try {
            Api.Result r = Api.hosted(activity, "GET",
                    "/agent/hosted/ext-apps/actions/" + Uri.encode(actionId), null);
            if (!r.ok() || r.json == null) { toast("空间动作读取失败，请回我的空间重试"); return; }
            JSONObject action = r.json.optJSONObject("action");
            if (action == null || !"approved".equals(action.optString("status"))) {
                toast("这个空间动作不是待执行状态");
                return;
            }
            if (!appId.equals(action.optString("appId"))) { toast("空间动作与应用不匹配"); return; }
            final String kind = action.optString("kind");
            final String target = action.optString("target");
            final String text = action.optString("text");
            if ("install".equals(kind) || "delete".equals(kind)) {
                toast("已在 Life 空间打开，请按批准内容手动完成");
                return;
            }
            final String script = buildScript(kind, target, text);
            new Handler(Looper.getMainLooper()).post(new Runnable() {
                @Override public void run() {
                    toast("正在 Life 空间执行已批准动作…");
                    webView.evaluateJavascript(script, null);
                }
            });
        } catch (Exception e) {
            toast("空间动作执行失败，请回我的空间重试");
        }
    }

    private String buildScript(String kind, String target, String text) {
        String cfg;
        try {
            cfg = new JSONObject()
                    .put("app", appId).put("kind", kind)
                    .put("target", target).put("text", text).toString();
        } catch (Exception e) { cfg = "{}"; }
        return "(function(){var C=" + cfg + ";"
            + "function rep(s){try{MLFExtAction.report(s)}catch(e){}}"
            + "function vis(e){if(!e)return false;var r=e.getBoundingClientRect();var st=getComputedStyle(e);return r.width>0&&r.height>0&&st.display!=='none'&&st.visibility!=='hidden'}"
            + "function txt(e){return ((e.innerText||e.textContent||'')+'').replace(/\\s+/g,' ').trim()}"
            + "function loginWall(){var b=txt(document.body).slice(0,4000);"
            + "if(document.querySelector('input[type=password]')&&vis(document.querySelector('input[type=password]')))return true;"
            + "return /Log in to Telegram|登录 Telegram|扫码登录|Log in by QR|Link with phone number|使用 WhatsApp 扫描|扫描二维码登录|Scan this QR code/i.test(b)}"
            + "function aliases(){var a=[C.target];if(/saved messages/i.test(C.target))a=a.concat(['Saved Messages','收藏夹','已保存消息','儲存訊息']);return a.filter(Boolean)}"
            + "function findTarget(){var as=aliases();if(!as.length)return null;var els=[].slice.call(document.querySelectorAll('a,button,[role=button],[role=listitem],li,div,span')).filter(vis);"
            + "for(var i=0;i<as.length;i++){var exact=els.filter(function(e){return txt(e)===as[i]});if(exact.length)return exact.sort(function(x,y){return txt(x).length-txt(y).length})[0]}"
            + "for(var j=0;j<as.length;j++){var part=els.filter(function(e){var t=txt(e);return t.indexOf(as[j])>=0&&t.length<as[j].length+80});if(part.length)return part.sort(function(x,y){return txt(x).length-txt(y).length})[0]}return null}"
            + "function composer(){var sels=['[contenteditable=\"true\"]','textarea','input[type=\"text\"]'];for(var i=0;i<sels.length;i++){var els=[].slice.call(document.querySelectorAll(sels[i])).filter(vis);"
            + "els=els.filter(function(e){var ph=(e.getAttribute('placeholder')||e.getAttribute('aria-label')||'');return !/search|搜索|查找/i.test(ph)});"
            + "if(els.length)return els.sort(function(a,b){return b.getBoundingClientRect().bottom-a.getBoundingClientRect().bottom})[0]}return null}"
            + "function fill(e){e.focus();try{document.execCommand('selectAll',false,null)}catch(x){}"
            + "var ok=false;try{ok=document.execCommand('insertText',false,C.text)}catch(x){}"
            + "if(!ok){if('value' in e){e.value=C.text}else{e.textContent=C.text}}"
            + "e.dispatchEvent(new InputEvent('input',{bubbles:true,inputType:'insertText',data:C.text}));e.dispatchEvent(new Event('change',{bubbles:true}))}"
            + "function sendBtn(){var els=[].slice.call(document.querySelectorAll('button,[role=button]')).filter(vis);"
            + "return els.filter(function(e){var s=((e.getAttribute('aria-label')||'')+' '+(e.getAttribute('title')||'')+' '+txt(e)+' '+(e.className||''));return /send|发送|傳送/i.test(s)})[0]||null}"
            + "var tries=0;function step(){tries++;"
            + "if(loginWall()){rep('login_required');return}"
            + "var comp=composer();"
            + "if(!comp||tries<3){var t=findTarget();if(t){t.click()}}"
            + "comp=composer();"
            + "if(!comp){if(tries<40)return setTimeout(step,500);rep('failed_no_composer');return}"
            + "fill(comp);"
            + "if(C.kind==='draft'){rep('done');return}"
            + "setTimeout(function(){var b=sendBtn();if(b){b.click()}else{comp.dispatchEvent(new KeyboardEvent('keydown',{key:'Enter',code:'Enter',bubbles:true}));comp.dispatchEvent(new KeyboardEvent('keyup',{key:'Enter',code:'Enter',bubbles:true}))}"
            + "setTimeout(function(){var c2=composer();var left=c2?((c2.value||txt(c2))||''):'';"
            + "if(txt(document.body).indexOf(C.text)>=0&&left.indexOf(C.text)<0)rep('done');else rep('uncertain')},1800)},700)}"
            + "setTimeout(step,900);})();";
    }

    private void toast(final String msg) {
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override public void run() {
                Toast.makeText(activity, msg, Toast.LENGTH_LONG).show();
            }
        });
    }

    public final class Bridge {
        @JavascriptInterface
        public void report(final String status) {
            if (!active() || reported) return;
            // Only the space page for this app may report, once.
            if (!hostMatches(lastUrl)) return;
            reported = true;
            if ("login_required".equals(status)) {
                toast("请先在 Life 空间里登录一次，登录后回我的空间重新点执行");
                return;
            }
            if ("done".equals(status)) {
                new Thread(new Runnable() {
                    @Override public void run() {
                        try {
                            JSONObject body = new JSONObject().put("decision", "done");
                            Api.Result r = Api.hosted(activity, "POST",
                                    "/agent/hosted/ext-apps/actions/" + Uri.encode(actionId), body);
                            toast(r.ok() ? "已在 Life 空间执行完成" : "已执行，但完成状态回写失败");
                        } catch (Exception e) {
                            toast("已执行，但完成状态回写失败");
                        }
                    }
                }, "ext-space-done").start();
                return;
            }
            if ("uncertain".equals(status)) {
                toast("已尝试发送，但没确认成功，请在空间里看一眼");
                return;
            }
            toast("空间里没找到输入框，请手动完成已批准内容");
        }
    }
}
