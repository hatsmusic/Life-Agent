package me.botswork.app;

import android.app.Activity;
import android.app.Dialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;

/**
 * Pre-permission explanation sheet (Life 2.0.9).
 *
 * The Android system permission dialog only says the app wants to
 * "record audio", which reads as surveillance out of context. This
 * sheet is shown first, in the language the web UI is using, and
 * says in plain words: microphone = voice input, recording happens
 * only while the user is speaking after tapping the mic, and
 * declining is fine (typing still works). Only if the user taps
 * Continue does the caller fire the system RECORD_AUDIO / CAMERA
 * request. Nothing here ever requests a permission on launch.
 *
 * Monochrome by design: neutral surfaces from Ui tokens, one
 * inverted primary button, self-drawn vector icon, no emoji.
 */
public final class PermissionSheet {

    public static final int KIND_MIC = 1;
    public static final int KIND_CAMERA = 2;
    public static final int KIND_BOTH = 3;

    public interface Callback {
        void onContinue();
        void onDecline();
    }

    private PermissionSheet() {}

    /** Normalise a BCP-47 tag ("zh-Hans", "en-US") to a shipped language. */
    public static String normalizeLang(String tag) {
        if (tag == null) return deviceLang();
        String t = tag.trim().replace('"', ' ').trim().toLowerCase(Locale.US);
        if (t.length() >= 2) {
            String code = t.substring(0, 2);
            if (textsFor(code) != null) return code;
        }
        return deviceLang();
    }

    private static String deviceLang() {
        String code = Locale.getDefault().getLanguage();
        if (code != null && textsFor(code.toLowerCase(Locale.US)) != null) {
            return code.toLowerCase(Locale.US);
        }
        return "en";
    }

    /**
     * Explanation before any system dialog.
     *
     * @param host      null for Life's own pages; otherwise the
     *                  external site asking, named in the title.
     * @param systemNext true when Continue leads to the Android
     *                  system permission dialog; false when the
     *                  system permission is already granted and
     *                  Continue only allows this one web request.
     */
    public static Dialog showExplanation(Activity activity, Ui ui, String lang,
                                         int kind, String host,
                                         boolean systemNext,
                                         final Callback callback) {
        String[] t = textsFor(lang);
        if (t == null) t = textsFor("en");
        String title;
        String body;
        if (host != null) {
            title = String.format(t[kind == KIND_MIC ? EXT_TITLE_MIC
                    : kind == KIND_CAMERA ? EXT_TITLE_CAM : EXT_TITLE_BOTH], host);
            body = t[EXT_BODY];
        } else {
            title = t[kind == KIND_MIC ? TITLE_MIC
                    : kind == KIND_CAMERA ? TITLE_CAM : TITLE_BOTH];
            body = t[kind == KIND_MIC ? BODY_MIC
                    : kind == KIND_CAMERA ? BODY_CAM : BODY_BOTH];
        }
        final boolean[] answered = {false};
        Dialog dialog = buildSheet(activity, ui, lang, kind, title, body,
                systemNext ? t[NOTE_SYSTEM] : t[NOTE_ONCE],
                systemNext ? t[CONTINUE] : t[ALLOW_ONCE],
                new Runnable() {
                    @Override public void run() {
                        if (!answered[0]) { answered[0] = true; callback.onContinue(); }
                    }
                },
                t[NOT_NOW],
                new Runnable() {
                    @Override public void run() {
                        if (!answered[0]) { answered[0] = true; callback.onDecline(); }
                    }
                },
                null, null);
        dialog.setOnCancelListener(new DialogInterface.OnCancelListener() {
            @Override public void onCancel(DialogInterface d) {
                if (!answered[0]) { answered[0] = true; callback.onDecline(); }
            }
        });
        dialog.show();
        return dialog;
    }

    /**
     * Guidance after the system dialog was denied: how to turn the
     * permission on in system settings, plus (while Android still
     * allows asking again) a retry. The web request itself is
     * already denied at this point, so the copy tells the user to
     * tap the mic again after enabling.
     */
    public static Dialog showDenied(final Activity activity, Ui ui, String lang,
                                    int kind, boolean canRetry,
                                    final Runnable retry) {
        String[] t = textsFor(lang);
        if (t == null) t = textsFor("en");
        String title = t[kind == KIND_MIC ? DENIED_TITLE_MIC
                : kind == KIND_CAMERA ? DENIED_TITLE_CAM : DENIED_TITLE_BOTH];
        Dialog dialog = buildSheet(activity, ui, lang, kind, title, t[DENIED_BODY],
                null,
                t[GO_SETTINGS],
                new Runnable() {
                    @Override public void run() {
                        try {
                            Intent i = new Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:" + activity.getPackageName()));
                            activity.startActivity(i);
                        } catch (Exception ignored) {}
                    }
                },
                t[NOT_NOW], null,
                canRetry ? t[RETRY] : null, retry);
        dialog.show();
        return dialog;
    }

    public static String grantedToast(String lang) {
        String[] t = textsFor(lang);
        return (t != null ? t : textsFor("en"))[GRANTED_TOAST];
    }

    // ---------------- sheet construction ----------------

    private static Dialog buildSheet(final Activity activity, Ui ui, String lang,
                                     int kind, String title, String body,
                                     String note,
                                     String primaryLabel, final Runnable primary,
                                     String secondaryLabel, final Runnable secondary,
                                     String tertiaryLabel, final Runnable tertiary) {
        final Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout sheet = new LinearLayout(activity);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackground(ui.corners(ui.card, ui.border, activity, 28, 28, 0, 0));
        int pad = Ui.dp(activity, 24);
        sheet.setPadding(pad, Ui.dp(activity, 12), pad, Ui.dp(activity, 28));
        if ("ar".equals(lang)) sheet.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        // Grab handle.
        View handle = new View(activity);
        handle.setBackground(ui.box(ui.border, 0, 999, activity));
        LinearLayout.LayoutParams handleLp = new LinearLayout.LayoutParams(
                Ui.dp(activity, 40), Ui.dp(activity, 4));
        handleLp.gravity = Gravity.CENTER_HORIZONTAL;
        handleLp.bottomMargin = Ui.dp(activity, 20);
        sheet.addView(handle, handleLp);

        // Neutral icon tile, monochrome line icon.
        FrameLayout tile = new FrameLayout(activity);
        tile.setBackground(ui.box(ui.chip, ui.border, 16, activity));
        Ui.IconView icon = new Ui.IconView(activity,
                kind == KIND_CAMERA ? Ui.ICON_CAMERA : Ui.ICON_MIC, ui.fg);
        icon.glyph(26);
        tile.addView(icon, new FrameLayout.LayoutParams(
                Ui.dp(activity, 52), Ui.dp(activity, 52)));
        LinearLayout.LayoutParams tileLp = new LinearLayout.LayoutParams(
                Ui.dp(activity, 52), Ui.dp(activity, 52));
        tileLp.bottomMargin = Ui.dp(activity, 16);
        sheet.addView(tile, tileLp);

        TextView titleView = new TextView(activity);
        titleView.setText(title);
        titleView.setTextColor(ui.fg);
        titleView.setTextSize(20);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setLineSpacing(0, 1.25f);
        sheet.addView(titleView);

        TextView bodyView = new TextView(activity);
        bodyView.setText(body);
        bodyView.setTextColor(ui.sub);
        bodyView.setTextSize(15);
        bodyView.setLineSpacing(0, 1.4f);
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        bodyLp.topMargin = Ui.dp(activity, 10);
        sheet.addView(bodyView, bodyLp);

        if (note != null) {
            TextView noteView = new TextView(activity);
            noteView.setText(note);
            noteView.setTextColor(ui.sub);
            noteView.setTextSize(13);
            noteView.setLineSpacing(0, 1.4f);
            LinearLayout.LayoutParams noteLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            noteLp.topMargin = Ui.dp(activity, 12);
            sheet.addView(noteView, noteLp);
        }

        sheet.addView(button(activity, ui, primaryLabel, true,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        dialog.dismiss();
                        if (primary != null) primary.run();
                    }
                }), buttonLp(activity, 24));
        sheet.addView(button(activity, ui, secondaryLabel, false,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        dialog.dismiss();
                        if (secondary != null) secondary.run();
                    }
                }), buttonLp(activity, 10));
        if (tertiaryLabel != null) {
            TextView link = new TextView(activity);
            link.setText(tertiaryLabel);
            link.setTextColor(ui.fg);
            link.setTextSize(15);
            link.setGravity(Gravity.CENTER);
            link.setMinHeight(Ui.dp(activity, 48));
            link.setPadding(0, Ui.dp(activity, 14), 0, Ui.dp(activity, 6));
            link.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    dialog.dismiss();
                    if (tertiary != null) tertiary.run();
                }
            });
            sheet.addView(link, buttonLp(activity, 2));
        }

        dialog.setContentView(sheet);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            window.setGravity(Gravity.BOTTOM);
            window.setDimAmount(0.45f);
        }
        return dialog;
    }

    private static LinearLayout.LayoutParams buttonLp(Activity a, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 52));
        lp.topMargin = Ui.dp(a, topDp);
        return lp;
    }

    private static TextView button(Activity activity, Ui ui, String label,
                                   boolean primary, View.OnClickListener click) {
        TextView b = new TextView(activity);
        b.setText(label);
        b.setGravity(Gravity.CENTER);
        b.setTextSize(16);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(primary ? ui.onAccent : ui.fg);
        b.setBackground(ui.box(primary ? ui.accent : ui.chip,
                primary ? 0 : ui.border, 999, activity));
        b.setOnClickListener(click);
        return b;
    }

    // ---------------- copy (15 shipped languages) ----------------
    // Index order is fixed; every language fills every slot.
    private static final int TITLE_MIC = 0, BODY_MIC = 1,
            TITLE_CAM = 2, BODY_CAM = 3, TITLE_BOTH = 4, BODY_BOTH = 5,
            NOTE_SYSTEM = 6, NOTE_ONCE = 7, CONTINUE = 8, ALLOW_ONCE = 9,
            NOT_NOW = 10, DENIED_TITLE_MIC = 11, DENIED_TITLE_CAM = 12,
            DENIED_TITLE_BOTH = 13, DENIED_BODY = 14, GO_SETTINGS = 15,
            RETRY = 16, GRANTED_TOAST = 17, EXT_TITLE_MIC = 18,
            EXT_TITLE_CAM = 19, EXT_TITLE_BOTH = 20, EXT_BODY = 21;

    private static String[] textsFor(String lang) {
        if (lang == null) return null;
        if ("zh".equals(lang)) return ZH;
        if ("en".equals(lang)) return EN;
        if ("es".equals(lang)) return ES;
        if ("fr".equals(lang)) return FR;
        if ("de".equals(lang)) return DE;
        if ("pt".equals(lang)) return PT;
        if ("ru".equals(lang)) return RU;
        if ("ja".equals(lang)) return JA;
        if ("ko".equals(lang)) return KO;
        if ("ar".equals(lang)) return AR;
        if ("hi".equals(lang)) return HI;
        if ("id".equals(lang)) return ID;
        if ("vi".equals(lang)) return VI;
        if ("th".equals(lang)) return TH;
        if ("tr".equals(lang)) return TR;
        return null;
    }

    private static final String[] ZH = {
        "使用麦克风进行语音输入",
        "Life 需要使用麦克风，把你说的话转成文字发到对话里。只在你点麦克风说话时才会录音，不说话时不会录。你可以拒绝，拒绝后仍可打字聊天。",
        "使用相机",
        "Life 需要使用相机来拍照或视频。只在你主动使用相机时才会开启。你可以拒绝，拒绝后仍可正常聊天。",
        "使用麦克风和相机",
        "Life 需要使用麦克风和相机来进行语音或视频。只在你主动使用时才会开启，不用时不会录音或拍摄。你可以拒绝，拒绝后仍可打字聊天。",
        "点「继续授权」后，系统还会弹出一次权限确认，请选择「使用应用时」或「仅这一次」。",
        "只允许这一次，下次使用时还会再问你。",
        "继续授权", "允许这一次", "暂不",
        "麦克风未开启", "相机未开启", "麦克风和相机未开启",
        "没有这个权限就不能使用刚才的功能。你可以去系统设置里为 Life 打开它，回来后再点一次麦克风；也可以继续打字聊天。",
        "去系统设置", "再次申请", "权限已开启，请再试一次刚才的操作",
        "%s 想使用你的麦克风", "%s 想使用你的相机", "%s 想使用你的麦克风和相机",
        "这是你正在浏览的外部网站，不是 Life 本身。只在你使用它的语音或视频功能时才会开启，你可以拒绝，拒绝不影响继续浏览。"
    };

    private static final String[] EN = {
        "Use the microphone for voice input",
        "Life needs the microphone to turn what you say into text in the chat. It only records while you are speaking after tapping the mic, never when you are not. You can decline and keep typing instead.",
        "Use the camera",
        "Life needs the camera for photos or video. It only turns on when you use the camera yourself. You can decline and keep chatting as usual.",
        "Use the microphone and camera",
        "Life needs the microphone and camera for voice or video. They only turn on while you are using them, never in the background. You can decline and keep typing instead.",
        "After you tap Continue, Android will show its own permission prompt. Choose \"While using the app\" or \"Only this time\".",
        "This allows it once. You will be asked again next time.",
        "Continue", "Allow once", "Not now",
        "Microphone is off", "Camera is off", "Microphone and camera are off",
        "That feature cannot work without this permission. You can turn it on for Life in system settings, then come back and tap the mic again, or just keep typing.",
        "Open system settings", "Ask again", "Permission on. Please try that again",
        "%s wants to use your microphone", "%s wants to use your camera",
        "%s wants to use your microphone and camera",
        "This is an external website you are browsing, not Life itself. It only turns on while you use its voice or video feature. You can decline and keep browsing."
    };

    private static final String[] ES = {
        "Usar el micrófono para dictar por voz",
        "Life necesita el micrófono para convertir lo que dices en texto en el chat. Solo graba mientras hablas después de tocar el micrófono, nunca en otro momento. Puedes rechazarlo y seguir escribiendo.",
        "Usar la cámara",
        "Life necesita la cámara para fotos o vídeo. Solo se activa cuando tú la usas. Puedes rechazarlo y seguir chateando como siempre.",
        "Usar el micrófono y la cámara",
        "Life necesita el micrófono y la cámara para voz o vídeo. Solo se activan mientras los usas, nunca en segundo plano. Puedes rechazarlo y seguir escribiendo.",
        "Al tocar Continuar, Android mostrará su propio aviso de permiso. Elige «Mientras se usa la app» o «Solo esta vez».",
        "Esto lo permite una vez. Se te preguntará de nuevo la próxima vez.",
        "Continuar", "Permitir una vez", "Ahora no",
        "El micrófono está desactivado", "La cámara está desactivada",
        "El micrófono y la cámara están desactivados",
        "Esa función no puede funcionar sin este permiso. Puedes activarlo para Life en los ajustes del sistema y volver a tocar el micrófono, o seguir escribiendo.",
        "Abrir ajustes del sistema", "Preguntar de nuevo",
        "Permiso activado. Inténtalo de nuevo",
        "%s quiere usar tu micrófono", "%s quiere usar tu cámara",
        "%s quiere usar tu micrófono y tu cámara",
        "Es un sitio web externo que estás visitando, no Life. Solo se activa mientras usas su función de voz o vídeo. Puedes rechazarlo y seguir navegando."
    };

    private static final String[] FR = {
        "Utiliser le microphone pour la saisie vocale",
        "Life a besoin du microphone pour transformer ce que vous dites en texte dans la conversation. Il n'enregistre que pendant que vous parlez après avoir touché le micro, jamais autrement. Vous pouvez refuser et continuer à écrire.",
        "Utiliser l'appareil photo",
        "Life a besoin de l'appareil photo pour les photos ou la vidéo. Il ne s'active que lorsque vous l'utilisez vous-même. Vous pouvez refuser et continuer à discuter normalement.",
        "Utiliser le microphone et l'appareil photo",
        "Life a besoin du microphone et de l'appareil photo pour la voix ou la vidéo. Ils ne s'activent que pendant leur utilisation, jamais en arrière-plan. Vous pouvez refuser et continuer à écrire.",
        "Après avoir touché Continuer, Android affichera sa propre demande d'autorisation. Choisissez « Pendant l'utilisation de l'appli » ou « Une seule fois ».",
        "Ceci l'autorise une fois. On vous le redemandera la prochaine fois.",
        "Continuer", "Autoriser une fois", "Pas maintenant",
        "Le microphone est désactivé", "L'appareil photo est désactivé",
        "Le microphone et l'appareil photo sont désactivés",
        "Cette fonction ne peut pas marcher sans cette autorisation. Vous pouvez l'activer pour Life dans les réglages du système, puis revenir toucher le micro, ou continuer à écrire.",
        "Ouvrir les réglages du système", "Demander à nouveau",
        "Autorisation activée. Réessayez",
        "%s veut utiliser votre microphone", "%s veut utiliser votre appareil photo",
        "%s veut utiliser votre microphone et votre appareil photo",
        "C'est un site web externe que vous visitez, pas Life lui-même. Il ne s'active que pendant l'utilisation de sa fonction vocale ou vidéo. Vous pouvez refuser et continuer à naviguer."
    };

    private static final String[] DE = {
        "Mikrofon für Spracheingabe verwenden",
        "Life braucht das Mikrofon, um das Gesagte in Text im Chat zu verwandeln. Es nimmt nur auf, während du nach dem Tippen auf das Mikrofon sprichst, sonst nie. Du kannst ablehnen und stattdessen tippen.",
        "Kamera verwenden",
        "Life braucht die Kamera für Fotos oder Video. Sie schaltet sich nur ein, wenn du sie selbst benutzt. Du kannst ablehnen und wie gewohnt weiterchatten.",
        "Mikrofon und Kamera verwenden",
        "Life braucht Mikrofon und Kamera für Sprache oder Video. Sie sind nur während der Nutzung aktiv, nie im Hintergrund. Du kannst ablehnen und stattdessen tippen.",
        "Nach dem Tippen auf Weiter zeigt Android seine eigene Berechtigungsabfrage. Wähle „Bei Verwendung der App“ oder „Nur dieses Mal“.",
        "Das erlaubt es einmal. Beim nächsten Mal wirst du erneut gefragt.",
        "Weiter", "Einmal erlauben", "Nicht jetzt",
        "Mikrofon ist aus", "Kamera ist aus", "Mikrofon und Kamera sind aus",
        "Diese Funktion geht ohne diese Berechtigung nicht. Du kannst sie für Life in den Systemeinstellungen einschalten und dann erneut auf das Mikrofon tippen, oder einfach weiter tippen.",
        "Systemeinstellungen öffnen", "Erneut fragen",
        "Berechtigung an. Bitte versuch es noch einmal",
        "%s möchte dein Mikrofon verwenden", "%s möchte deine Kamera verwenden",
        "%s möchte dein Mikrofon und deine Kamera verwenden",
        "Das ist eine externe Website, die du besuchst, nicht Life selbst. Sie wird nur aktiv, während du ihre Sprach- oder Videofunktion nutzt. Du kannst ablehnen und weiter surfen."
    };

    private static final String[] PT = {
        "Usar o microfone para entrada de voz",
        "O Life precisa do microfone para transformar o que você diz em texto no chat. Ele só grava enquanto você fala depois de tocar no microfone, nunca em outro momento. Você pode recusar e continuar digitando.",
        "Usar a câmera",
        "O Life precisa da câmera para fotos ou vídeo. Ela só liga quando você mesmo a usa. Você pode recusar e continuar conversando normalmente.",
        "Usar o microfone e a câmera",
        "O Life precisa do microfone e da câmera para voz ou vídeo. Eles só ligam enquanto você os usa, nunca em segundo plano. Você pode recusar e continuar digitando.",
        "Depois de tocar em Continuar, o Android mostrará seu próprio pedido de permissão. Escolha \"Durante o uso do app\" ou \"Somente desta vez\".",
        "Isso permite uma vez. Você será perguntado novamente na próxima vez.",
        "Continuar", "Permitir uma vez", "Agora não",
        "O microfone está desligado", "A câmera está desligada",
        "O microfone e a câmera estão desligados",
        "Esse recurso não funciona sem essa permissão. Você pode ativá-la para o Life nas configurações do sistema e tocar no microfone de novo, ou continuar digitando.",
        "Abrir configurações do sistema", "Perguntar de novo",
        "Permissão ativada. Tente de novo",
        "%s quer usar seu microfone", "%s quer usar sua câmera",
        "%s quer usar seu microfone e sua câmera",
        "Este é um site externo que você está visitando, não o Life. Ele só liga enquanto você usa o recurso de voz ou vídeo dele. Você pode recusar e continuar navegando."
    };

    private static final String[] RU = {
        "Использовать микрофон для голосового ввода",
        "Life нужен микрофон, чтобы превращать вашу речь в текст в чате. Запись идёт только пока вы говорите после нажатия на микрофон, и никогда в другое время. Можно отказаться и продолжать печатать.",
        "Использовать камеру",
        "Life нужна камера для фото или видео. Она включается только когда вы сами ею пользуетесь. Можно отказаться и продолжать общаться как обычно.",
        "Использовать микрофон и камеру",
        "Life нужны микрофон и камера для голоса или видео. Они работают только во время использования, никогда в фоне. Можно отказаться и продолжать печатать.",
        "После нажатия «Продолжить» Android покажет свой запрос разрешения. Выберите «При использовании приложения» или «Только в этот раз».",
        "Это разрешает один раз. В следующий раз спросим снова.",
        "Продолжить", "Разрешить один раз", "Не сейчас",
        "Микрофон выключен", "Камера выключена", "Микрофон и камера выключены",
        "Без этого разрешения функция не заработает. Его можно включить для Life в системных настройках, затем вернуться и снова нажать микрофон, или просто продолжать печатать.",
        "Открыть системные настройки", "Спросить ещё раз",
        "Разрешение включено. Попробуйте ещё раз",
        "%s хочет использовать ваш микрофон", "%s хочет использовать вашу камеру",
        "%s хочет использовать ваш микрофон и камеру",
        "Это внешний сайт, который вы просматриваете, а не сам Life. Он включается только пока вы пользуетесь его голосовой или видеофункцией. Можно отказаться и продолжать просмотр."
    };

    private static final String[] JA = {
        "音声入力にマイクを使う",
        "Life は、話した内容をチャットの文字に変換するためにマイクを使います。録音するのはマイクをタップして話している間だけです。拒否しても、文字入力でそのまま使えます。",
        "カメラを使う",
        "Life は写真や動画のためにカメラを使います。オンになるのは自分でカメラを使うときだけです。拒否しても、そのままチャットできます。",
        "マイクとカメラを使う",
        "Life は音声や動画のためにマイクとカメラを使います。オンになるのは使っている間だけで、バックグラウンドでは動きません。拒否しても、文字入力でそのまま使えます。",
        "「続ける」をタップすると、Android の許可画面が表示されます。「アプリの使用中のみ」または「今回のみ」を選んでください。",
        "今回だけ許可します。次回また確認します。",
        "続ける", "今回だけ許可", "今はしない",
        "マイクがオフです", "カメラがオフです", "マイクとカメラがオフです",
        "この許可がないとその機能は使えません。システム設定で Life の許可をオンにして、戻ってもう一度マイクをタップするか、文字入力を続けてください。",
        "システム設定を開く", "もう一度確認する", "許可がオンになりました。もう一度お試しください",
        "%s がマイクの使用を求めています", "%s がカメラの使用を求めています",
        "%s がマイクとカメラの使用を求めています",
        "これは閲覧中の外部サイトで、Life 本体ではありません。音声や動画の機能を使っている間だけオンになります。拒否しても閲覧は続けられます。"
    };

    private static final String[] KO = {
        "음성 입력에 마이크 사용",
        "Life는 말씀하신 내용을 채팅 텍스트로 바꾸기 위해 마이크가 필요합니다. 마이크를 눌러 말하는 동안에만 녹음하며, 그 외에는 녹음하지 않습니다. 거부해도 타이핑으로 계속 사용할 수 있습니다.",
        "카메라 사용",
        "Life는 사진이나 동영상을 위해 카메라가 필요합니다. 직접 카메라를 사용할 때만 켜집니다. 거부해도 평소처럼 채팅할 수 있습니다.",
        "마이크와 카메라 사용",
        "Life는 음성이나 동영상을 위해 마이크와 카메라가 필요합니다. 사용하는 동안에만 켜지며 백그라운드에서는 작동하지 않습니다. 거부해도 타이핑으로 계속 사용할 수 있습니다.",
        "계속을 누르면 Android 권한 화면이 표시됩니다. '앱 사용 중에만' 또는 '이번만'을 선택하세요.",
        "이번 한 번만 허용합니다. 다음에 다시 묻습니다.",
        "계속", "한 번만 허용", "나중에",
        "마이크가 꺼져 있습니다", "카메라가 꺼져 있습니다", "마이크와 카메라가 꺼져 있습니다",
        "이 권한이 없으면 해당 기능을 사용할 수 없습니다. 시스템 설정에서 Life 권한을 켠 뒤 돌아와 마이크를 다시 누르거나, 타이핑을 계속하세요.",
        "시스템 설정 열기", "다시 묻기", "권한이 켜졌습니다. 다시 시도해 주세요",
        "%s에서 마이크 사용을 요청합니다", "%s에서 카메라 사용을 요청합니다",
        "%s에서 마이크와 카메라 사용을 요청합니다",
        "지금 보고 있는 외부 웹사이트이며 Life 자체가 아닙니다. 음성이나 동영상 기능을 사용하는 동안에만 켜집니다. 거부해도 계속 둘러볼 수 있습니다."
    };

    private static final String[] AR = {
        "استخدام الميكروفون للإدخال الصوتي",
        "يحتاج Life إلى الميكروفون لتحويل ما تقوله إلى نص في المحادثة. يسجّل فقط أثناء تحدثك بعد الضغط على الميكروفون، وليس في أي وقت آخر. يمكنك الرفض والمتابعة بالكتابة.",
        "استخدام الكاميرا",
        "يحتاج Life إلى الكاميرا للصور أو الفيديو. تعمل فقط عندما تستخدمها بنفسك. يمكنك الرفض والمتابعة في المحادثة كالمعتاد.",
        "استخدام الميكروفون والكاميرا",
        "يحتاج Life إلى الميكروفون والكاميرا للصوت أو الفيديو. يعملان فقط أثناء الاستخدام، وليس في الخلفية أبدًا. يمكنك الرفض والمتابعة بالكتابة.",
        "بعد الضغط على متابعة، سيعرض Android طلب الإذن الخاص به. اختر «أثناء استخدام التطبيق» أو «هذه المرة فقط».",
        "هذا يسمح مرة واحدة. سنسألك مرة أخرى في المرة القادمة.",
        "متابعة", "السماح مرة واحدة", "ليس الآن",
        "الميكروفون متوقف", "الكاميرا متوقفة", "الميكروفون والكاميرا متوقفان",
        "لا يمكن أن تعمل هذه الميزة بدون هذا الإذن. يمكنك تشغيله لـ Life في إعدادات النظام ثم العودة والضغط على الميكروفون مجددًا، أو المتابعة بالكتابة.",
        "فتح إعدادات النظام", "السؤال مجددًا", "تم تشغيل الإذن. حاول مرة أخرى",
        "%s يريد استخدام الميكروفون", "%s يريد استخدام الكاميرا",
        "%s يريد استخدام الميكروفون والكاميرا",
        "هذا موقع خارجي تتصفحه، وليس Life نفسه. يعمل فقط أثناء استخدامك ميزة الصوت أو الفيديو فيه. يمكنك الرفض ومتابعة التصفح."
    };

    private static final String[] HI = {
        "वॉइस इनपुट के लिए माइक्रोफ़ोन का उपयोग करें",
        "Life को आपकी बात को चैट में टेक्स्ट में बदलने के लिए माइक्रोफ़ोन चाहिए। यह केवल तभी रिकॉर्ड करता है जब आप माइक टैप करके बोल रहे हों, अन्य समय कभी नहीं। आप मना करके टाइप करना जारी रख सकते हैं।",
        "कैमरे का उपयोग करें",
        "Life को फ़ोटो या वीडियो के लिए कैमरा चाहिए। यह केवल तभी चालू होता है जब आप खुद कैमरा इस्तेमाल करें। आप मना करके सामान्य रूप से चैट जारी रख सकते हैं।",
        "माइक्रोफ़ोन और कैमरे का उपयोग करें",
        "Life को वॉइस या वीडियो के लिए माइक्रोफ़ोन और कैमरा चाहिए। ये केवल इस्तेमाल के दौरान चालू होते हैं, बैकग्राउंड में कभी नहीं। आप मना करके टाइप करना जारी रख सकते हैं।",
        "जारी रखें टैप करने के बाद Android अपना अनुमति प्रॉम्प्ट दिखाएगा। \"ऐप इस्तेमाल करते समय\" या \"केवल इस बार\" चुनें।",
        "यह एक बार अनुमति देता है। अगली बार फिर पूछा जाएगा।",
        "जारी रखें", "एक बार अनुमति दें", "अभी नहीं",
        "माइक्रोफ़ोन बंद है", "कैमरा बंद है", "माइक्रोफ़ोन और कैमरा बंद हैं",
        "इस अनुमति के बिना वह सुविधा काम नहीं कर सकती। आप सिस्टम सेटिंग में Life के लिए इसे चालू करके वापस आकर माइक फिर से टैप कर सकते हैं, या टाइप करना जारी रख सकते हैं।",
        "सिस्टम सेटिंग खोलें", "फिर पूछें", "अनुमति चालू है। कृपया फिर कोशिश करें",
        "%s आपका माइक्रोफ़ोन इस्तेमाल करना चाहता है", "%s आपका कैमरा इस्तेमाल करना चाहता है",
        "%s आपका माइक्रोफ़ोन और कैमरा इस्तेमाल करना चाहता है",
        "यह वह बाहरी वेबसाइट है जिसे आप देख रहे हैं, Life स्वयं नहीं। यह केवल तब चालू होता है जब आप इसकी वॉइस या वीडियो सुविधा इस्तेमाल करें। आप मना करके ब्राउज़िंग जारी रख सकते हैं।"
    };

    private static final String[] ID = {
        "Gunakan mikrofon untuk input suara",
        "Life membutuhkan mikrofon untuk mengubah ucapanmu menjadi teks di chat. Rekaman hanya berjalan saat kamu berbicara setelah mengetuk mikrofon, tidak pernah di waktu lain. Kamu bisa menolak dan tetap mengetik.",
        "Gunakan kamera",
        "Life membutuhkan kamera untuk foto atau video. Kamera hanya menyala saat kamu sendiri yang menggunakannya. Kamu bisa menolak dan tetap chat seperti biasa.",
        "Gunakan mikrofon dan kamera",
        "Life membutuhkan mikrofon dan kamera untuk suara atau video. Keduanya hanya menyala saat digunakan, tidak pernah di latar belakang. Kamu bisa menolak dan tetap mengetik.",
        "Setelah mengetuk Lanjut, Android akan menampilkan permintaan izinnya. Pilih \"Saat aplikasi digunakan\" atau \"Hanya kali ini\".",
        "Ini mengizinkan satu kali. Kamu akan ditanya lagi lain kali.",
        "Lanjut", "Izinkan sekali", "Nanti saja",
        "Mikrofon mati", "Kamera mati", "Mikrofon dan kamera mati",
        "Fitur itu tidak bisa bekerja tanpa izin ini. Kamu bisa mengaktifkannya untuk Life di pengaturan sistem, lalu kembali dan ketuk mikrofon lagi, atau tetap mengetik.",
        "Buka pengaturan sistem", "Tanya lagi", "Izin aktif. Silakan coba lagi",
        "%s ingin menggunakan mikrofonmu", "%s ingin menggunakan kameramu",
        "%s ingin menggunakan mikrofon dan kameramu",
        "Ini situs eksternal yang sedang kamu kunjungi, bukan Life itu sendiri. Hanya menyala saat kamu memakai fitur suara atau videonya. Kamu bisa menolak dan tetap browsing."
    };

    private static final String[] VI = {
        "Dùng micro để nhập giọng nói",
        "Life cần micro để chuyển lời bạn nói thành văn bản trong cuộc trò chuyện. Chỉ ghi âm khi bạn đang nói sau khi chạm vào micro, không bao giờ vào lúc khác. Bạn có thể từ chối và tiếp tục gõ chữ.",
        "Dùng máy ảnh",
        "Life cần máy ảnh để chụp ảnh hoặc quay video. Chỉ bật khi chính bạn dùng máy ảnh. Bạn có thể từ chối và trò chuyện như thường.",
        "Dùng micro và máy ảnh",
        "Life cần micro và máy ảnh cho giọng nói hoặc video. Chỉ bật khi bạn đang dùng, không bao giờ chạy nền. Bạn có thể từ chối và tiếp tục gõ chữ.",
        "Sau khi chạm Tiếp tục, Android sẽ hiện hộp xin quyền của hệ thống. Hãy chọn \"Khi dùng ứng dụng\" hoặc \"Chỉ lần này\".",
        "Chỉ cho phép một lần. Lần sau sẽ hỏi lại.",
        "Tiếp tục", "Cho phép một lần", "Để sau",
        "Micro đang tắt", "Máy ảnh đang tắt", "Micro và máy ảnh đang tắt",
        "Tính năng đó không hoạt động nếu thiếu quyền này. Bạn có thể bật cho Life trong cài đặt hệ thống, rồi quay lại chạm micro lần nữa, hoặc cứ tiếp tục gõ chữ.",
        "Mở cài đặt hệ thống", "Hỏi lại", "Đã bật quyền. Hãy thử lại",
        "%s muốn dùng micro của bạn", "%s muốn dùng máy ảnh của bạn",
        "%s muốn dùng micro và máy ảnh của bạn",
        "Đây là trang web bên ngoài bạn đang xem, không phải Life. Chỉ bật khi bạn dùng tính năng giọng nói hoặc video của trang. Bạn có thể từ chối và tiếp tục duyệt web."
    };

    private static final String[] TH = {
        "ใช้ไมโครโฟนเพื่อป้อนเสียง",
        "Life ต้องการไมโครโฟนเพื่อแปลงคำพูดของคุณเป็นข้อความในแชท จะบันทึกเฉพาะตอนที่คุณพูดหลังแตะไมโครโฟนเท่านั้น ไม่บันทึกในเวลาอื่น คุณสามารถปฏิเสธและพิมพ์ต่อได้",
        "ใช้กล้อง",
        "Life ต้องการกล้องสำหรับภาพถ่ายหรือวิดีโอ จะเปิดเฉพาะตอนที่คุณใช้กล้องเองเท่านั้น คุณสามารถปฏิเสธและแชทต่อได้ตามปกติ",
        "ใช้ไมโครโฟนและกล้อง",
        "Life ต้องการไมโครโฟนและกล้องสำหรับเสียงหรือวิดีโอ จะเปิดเฉพาะระหว่างใช้งาน ไม่ทำงานเบื้องหลัง คุณสามารถปฏิเสธและพิมพ์ต่อได้",
        "หลังจากแตะดำเนินการต่อ Android จะแสดงหน้าขอสิทธิ์ของระบบ โปรดเลือก \"ขณะใช้แอป\" หรือ \"เฉพาะครั้งนี้\"",
        "อนุญาตเพียงครั้งเดียว ครั้งหน้าจะถามอีก",
        "ดำเนินการต่อ", "อนุญาตครั้งเดียว", "ไว้ทีหลัง",
        "ไมโครโฟนปิดอยู่", "กล้องปิดอยู่", "ไมโครโฟนและกล้องปิดอยู่",
        "ฟีเจอร์นั้นทำงานไม่ได้หากไม่มีสิทธิ์นี้ คุณสามารถเปิดให้ Life ในการตั้งค่าระบบ แล้วกลับมาแตะไมโครโฟนอีกครั้ง หรือพิมพ์ต่อได้เลย",
        "เปิดการตั้งค่าระบบ", "ถามอีกครั้ง", "เปิดสิทธิ์แล้ว โปรดลองอีกครั้ง",
        "%s ต้องการใช้ไมโครโฟนของคุณ", "%s ต้องการใช้กล้องของคุณ",
        "%s ต้องการใช้ไมโครโฟนและกล้องของคุณ",
        "นี่คือเว็บไซต์ภายนอกที่คุณกำลังดู ไม่ใช่ตัว Life จะเปิดเฉพาะตอนที่คุณใช้ฟีเจอร์เสียงหรือวิดีโอของเว็บนั้น คุณสามารถปฏิเสธและดูเว็บต่อได้"
    };

    private static final String[] TR = {
        "Sesli giriş için mikrofonu kullan",
        "Life, söylediklerini sohbette metne dönüştürmek için mikrofona ihtiyaç duyar. Yalnızca mikrofona dokunup konuşurken kaydeder, başka zaman asla. Reddedip yazmaya devam edebilirsin.",
        "Kamerayı kullan",
        "Life, fotoğraf veya video için kameraya ihtiyaç duyar. Yalnızca sen kamerayı kullandığında açılır. Reddedip her zamanki gibi sohbete devam edebilirsin.",
        "Mikrofonu ve kamerayı kullan",
        "Life, ses veya video için mikrofon ve kameraya ihtiyaç duyar. Yalnızca kullanırken açılırlar, arka planda asla. Reddedip yazmaya devam edebilirsin.",
        "Devam'a dokunduktan sonra Android kendi izin ekranını gösterir. \"Uygulama kullanılırken\" veya \"Yalnızca bu sefer\" seçeneğini seç.",
        "Bu, bir kez izin verir. Bir dahaki sefere tekrar sorulur.",
        "Devam", "Bir kez izin ver", "Şimdi değil",
        "Mikrofon kapalı", "Kamera kapalı", "Mikrofon ve kamera kapalı",
        "Bu izin olmadan o özellik çalışamaz. Sistem ayarlarında Life için açıp geri dönerek mikrofona tekrar dokunabilir ya da yazmaya devam edebilirsin.",
        "Sistem ayarlarını aç", "Tekrar sor", "İzin açık. Lütfen tekrar dene",
        "%s mikrofonunu kullanmak istiyor", "%s kameranı kullanmak istiyor",
        "%s mikrofonunu ve kameranı kullanmak istiyor",
        "Bu, gezdiğin harici bir web sitesi, Life'nin kendisi değil. Yalnızca ses veya video özelliğini kullanırken açılır. Reddedip gezinmeye devam edebilirsin."
    };
}
