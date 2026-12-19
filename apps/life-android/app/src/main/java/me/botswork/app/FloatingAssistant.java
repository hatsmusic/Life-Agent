package me.botswork.app;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

/**
 * Floating assistant (悬浮助手) P0 state + copy.
 *
 * Route (sketch 2026-12-16, approved): a native foreground
 * service owns only the bubble (WindowManager overlay); tapping it
 * opens FloatingActivity, a translucent card reusing the existing
 * WebView frontend session (same login cookie / proxy / DOM
 * storage, so it lands back on the current session instead of a
 * new chat). No WebView inside the overlay itself.
 *
 * Default OFF, manual enable only. Without the
 * SYSTEM_ALERT_WINDOW permission the service still runs and the
 * persistent notification opens the current session, so the entry
 * is never dead.
 *
 * Copy follows the Downloads/PermissionSheet pattern: one string
 * table per shipped language (15), picked by device language.
 * (Older native pages such as SettingsActivity are still
 * Chinese-only; new copy here covers all 15.)
 */
public final class FloatingAssistant {
    private FloatingAssistant() {}

    private static final String PREFS = "life_floating";
    private static final String K_ENABLED = "enabled";
    private static final String K_MUTED = "muted";
    private static final String K_LOCK_HIDE = "lock_hide";
    private static final String K_SIDE = "side";       // 0 left, 1 right
    private static final String K_Y_FRAC = "y_frac";   // 0..1 of screen height
    private static final String K_BADGE = "badge";     // approval badge count
    private static final String K_RUNNING = "running"; // true run signal
    private static final String K_RUNNING_AT = "running_at";

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isEnabled(Context ctx) {
        return prefs(ctx).getBoolean(K_ENABLED, false);
    }

    public static void setEnabled(Context ctx, boolean on) {
        prefs(ctx).edit().putBoolean(K_ENABLED, on).apply();
    }

    /** Muted = badge + running dot hidden (long-press menu 静音). */
    public static boolean isMuted(Context ctx) {
        return prefs(ctx).getBoolean(K_MUTED, false);
    }

    public static void setMuted(Context ctx, boolean muted) {
        prefs(ctx).edit().putBoolean(K_MUTED, muted).apply();
        FloatingBubbleService.refreshState();
    }

    public static boolean hideOnLock(Context ctx) {
        return prefs(ctx).getBoolean(K_LOCK_HIDE, true);
    }

    public static void setHideOnLock(Context ctx, boolean hide) {
        prefs(ctx).edit().putBoolean(K_LOCK_HIDE, hide).apply();
        FloatingBubbleService.refreshState();
    }

    public static int side(Context ctx) {
        return prefs(ctx).getInt(K_SIDE, 1);
    }

    public static float yFrac(Context ctx) {
        return prefs(ctx).getFloat(K_Y_FRAC, 0.38f);
    }

    public static void savePosition(Context ctx, int side, float yFrac) {
        prefs(ctx).edit().putInt(K_SIDE, side)
                .putFloat(K_Y_FRAC, yFrac).apply();
    }

    /**
     * Approval badge count. Plumbing only in P0: the native layer
     * has no live approval signal yet (that lives in the web
     * frontend), so nothing calls this with a real count and the
     * badge stays hidden at 0 rather than showing a fake number.
     * A future web bridge can call setBadgeCount() and the bubble
     * updates in place.
     */
    public static int badgeCount(Context ctx) {
        return prefs(ctx).getInt(K_BADGE, 0);
    }

    public static void setBadgeCount(Context ctx, int count) {
        prefs(ctx).edit().putInt(K_BADGE, Math.max(0, count)).apply();
        FloatingBubbleService.refreshState();
    }

    /**
     * True running signal from the web frontend via the
     * MLFProxy.setAssistantState bridge (2.0.23). The green dot
     * shows only while this is set; a stale signal (page died
     * without clearing, >10 min without heartbeat) reads as not
     * running so the bubble never claims work that is not there.
     */
    public static void setAssistantState(Context ctx, boolean running,
                                         int approvals) {
        prefs(ctx).edit()
                .putBoolean(K_RUNNING, running)
                .putLong(K_RUNNING_AT, System.currentTimeMillis())
                .putInt(K_BADGE, Math.max(0, approvals))
                .apply();
        FloatingBubbleService.refreshState();
    }

    public static boolean isRunning(Context ctx) {
        SharedPreferences p = prefs(ctx);
        if (!p.getBoolean(K_RUNNING, false)) return false;
        long at = p.getLong(K_RUNNING_AT, 0L);
        return at > 0 && System.currentTimeMillis() - at < 10L * 60L * 1000L;
    }

    /** True when the bubble may be drawn over other apps. */
    public static boolean canOverlay(Context ctx) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true;
        try {
            return Settings.canDrawOverlays(ctx);
        } catch (Exception e) {
            return false;
        }
    }

    /** System page for the overlay permission, with fallbacks. */
    public static boolean openOverlaySettings(Context ctx) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                Intent i = new Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + ctx.getPackageName()));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
                return true;
            } catch (Exception ignored) {}
            try {
                Intent i = new Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
                return true;
            } catch (Exception ignored) {}
        }
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + ctx.getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    public static boolean hasNotificationPermission(Context ctx) {
        if (Build.VERSION.SDK_INT < 33) return true;
        return ctx.checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    /**
     * Start the bubble service when the user has enabled it.
     * Called from foreground surfaces (main WebActivity, settings)
     * so the foreground-service start is always legal; after a
     * reboot or process kill the bubble returns on next app open
     * instead of needing a boot receiver.
     */
    public static void ensureServiceIfEnabled(Context ctx) {
        if (isEnabled(ctx)) FloatingBubbleService.start(ctx);
    }

    /** Open the current session as the floating card (or login). */
    public static void openSession(Context ctx) {
        boolean loggedIn = SessionStore.isLoggedIn(ctx)
                || WebActivity.hasWebSessionCookie();
        Intent i = new Intent(ctx, loggedIn
                ? FloatingActivity.class : MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        ctx.startActivity(i);
    }

    // ---------------- copy (15 shipped languages) ----------------
    public static final int S_TITLE = 0, S_SUB_OFF = 1, S_SUB_BUBBLE = 2,
            S_SUB_NOTIF = 3, S_DESC = 4, S_SHOW_BUBBLE = 5,
            S_OVERLAY_NEED = 6, S_REMIND = 7, S_REMIND_SUB = 8,
            S_LOCK_HIDE = 9, S_LOCK_HIDE_SUB = 10, S_GO_SYSTEM = 11,
            S_DEGRADE_NOTE = 12, S_OVERLAY_GRANTED = 13, S_COLLAPSE = 14,
            S_OPEN_IN_LIFE = 15, S_CLOSE = 16, S_MUTE = 17,
            S_UNMUTE = 18, S_NOTIF_TITLE = 19, S_NOTIF_BUBBLE = 20,
            S_NOTIF_DEGRADE = 21, S_OPEN_SESSION = 22, S_BUBBLE_A11Y = 23,
            S_ENABLED_TOAST = 24, S_DISABLED_TOAST = 25,
            S_MUTED_TOAST = 26, S_UNMUTED_TOAST = 27, S_DRAG_NOTE = 28,
            S_NOTIF_PERM = 29, S_NOTIF_PERM_SUB = 30, S_ALLOW = 31,
            S_GRANTED = 32, S_NOT_GRANTED = 33;

    public static String t(Context ctx, int idx) {
        String[] arr = textsFor(PermissionSheet.normalizeLang(null));
        if (arr == null) arr = EN;
        return idx < arr.length ? arr[idx] : EN[idx];
    }

    /** Settings-row state line. */
    public static String statusText(Context ctx) {
        if (!isEnabled(ctx)) return t(ctx, S_SUB_OFF);
        return t(ctx, canOverlay(ctx) ? S_SUB_BUBBLE : S_SUB_NOTIF);
    }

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
        "悬浮助手", "未开启 · 点按设置", "已开启 · 气泡显示中",
        "已开启 · 通知模式（未授予悬浮窗权限）",
        "切到别的 App 时，Life 气泡留在屏幕边缘；点开就是当前会话，不新建聊天。",
        "显示悬浮气泡", "需要系统「显示在其他应用上层」权限",
        "待批准时提醒", "气泡角标 + 运行点",
        "锁屏时隐藏", "解锁后恢复",
        "去系统设置开启", "不开权限也能用通知打开当前会话",
        "已允许显示在其他应用上层", "收起", "在 Life 中打开", "关闭",
        "静音", "取消静音", "悬浮助手已开启",
        "点按打开当前会话 · 长按气泡可关闭",
        "点按打开当前会话 · 授予悬浮窗权限后显示气泡",
        "打开会话", "Life 悬浮气泡，点按打开当前会话，长按打开菜单",
        "悬浮助手已开启", "悬浮助手已关闭",
        "已静音，角标和运行点已隐藏", "已取消静音",
        "气泡可拖动，松手自动贴边半收起；长按可收起、关闭或静音。",
        "通知权限", "运行时保留一条低调通知，可打开会话或关闭气泡",
        "去允许", "已允许", "未允许"};
    private static final String[] EN = {
        "Floating assistant", "Off · tap to set up", "On · bubble showing",
        "On · notification mode (overlay permission not granted)",
        "When you switch to another app, the Life bubble stays at the screen edge; tap it to return to the current session, no new chat.",
        "Show floating bubble", "Needs the system \"Display over other apps\" permission",
        "Remind on approvals", "Bubble badge + running dot",
        "Hide on lock screen", "Restores after unlock",
        "Open system settings", "Without the permission, a notification still opens the current session",
        "Allowed to display over other apps", "Collapse", "Open in Life", "Close",
        "Mute", "Unmute", "Floating assistant is on",
        "Tap to open the current session · long-press the bubble to close",
        "Tap to open the current session · grant overlay permission to show the bubble",
        "Open session", "Life floating bubble. Tap to open the current session, long-press for menu.",
        "Floating assistant on", "Floating assistant off",
        "Muted — badge and running dot hidden", "Unmuted",
        "Drag the bubble; it snaps to the edge half-tucked. Long-press to collapse, close or mute.",
        "Notification permission", "Keeps one quiet notification while running, to open the session or close the bubble",
        "Allow", "Allowed", "Not allowed"};
    private static final String[] ES = {
        "Asistente flotante", "Desactivado · toca para configurar", "Activado · burbuja visible",
        "Activado · modo notificación (sin permiso de superposición)",
        "Al cambiar a otra app, la burbuja de Life queda en el borde; tócala para volver a la sesión actual, sin chat nuevo.",
        "Mostrar burbuja flotante", "Necesita el permiso del sistema «Mostrar sobre otras apps»",
        "Avisar de aprobaciones", "Insignia + punto de actividad",
        "Ocultar en pantalla de bloqueo", "Vuelve al desbloquear",
        "Abrir ajustes del sistema", "Sin el permiso, una notificación abre la sesión actual",
        "Permitido mostrar sobre otras apps", "Contraer", "Abrir en Life", "Cerrar",
        "Silenciar", "Activar sonido", "Asistente flotante activado",
        "Toca para abrir la sesión actual · mantén pulsada la burbuja para cerrar",
        "Toca para abrir la sesión actual · concede el permiso para ver la burbuja",
        "Abrir sesión", "Burbuja flotante de Life. Toca para abrir la sesión actual, mantén pulsado para el menú.",
        "Asistente flotante activado", "Asistente flotante desactivado",
        "Silenciado: insignia y punto ocultos", "Sonido activado",
        "Arrastra la burbuja; se pega al borde semioculta. Mantén pulsado para contraer, cerrar o silenciar.",
        "Permiso de notificaciones", "Mantiene una notificación discreta para abrir la sesión o cerrar la burbuja",
        "Permitir", "Permitido", "No permitido"};
    private static final String[] FR = {
        "Assistant flottant", "Désactivé · touchez pour configurer", "Activé · bulle affichée",
        "Activé · mode notification (superposition non autorisée)",
        "Quand vous passez à une autre appli, la bulle Life reste au bord de l'écran ; touchez-la pour revenir à la session en cours, sans nouveau chat.",
        "Afficher la bulle flottante", "Nécessite l'autorisation système « Afficher par-dessus les autres applis »",
        "Rappeler les approbations", "Badge + point d'activité",
        "Masquer sur l'écran de verrouillage", "Revient après déverrouillage",
        "Ouvrir les réglages système", "Sans l'autorisation, une notification ouvre la session en cours",
        "Affichage par-dessus les autres applis autorisé", "Réduire", "Ouvrir dans Life", "Fermer",
        "Silencieux", "Réactiver le son", "Assistant flottant activé",
        "Touchez pour ouvrir la session en cours · appui long sur la bulle pour fermer",
        "Touchez pour ouvrir la session en cours · autorisez la superposition pour voir la bulle",
        "Ouvrir la session", "Bulle flottante Life. Touchez pour ouvrir la session en cours, appui long pour le menu.",
        "Assistant flottant activé", "Assistant flottant désactivé",
        "Silencieux — badge et point masqués", "Son réactivé",
        "Glissez la bulle ; elle se colle au bord, à moitié rentrée. Appui long pour réduire, fermer ou mettre en silencieux.",
        "Autorisation de notification", "Garde une notification discrète pour ouvrir la session ou fermer la bulle",
        "Autoriser", "Autorisé", "Non autorisé"};
    private static final String[] DE = {
        "Schwebender Assistent", "Aus · tippen zum Einrichten", "An · Blase sichtbar",
        "An · Benachrichtigungsmodus (Overlay nicht erlaubt)",
        "Beim Wechsel zu einer anderen App bleibt die Life-Blase am Bildschirmrand; tippe darauf, um zur aktuellen Sitzung zurückzukehren, ohne neuen Chat.",
        "Schwebende Blase zeigen", "Braucht die Systemerlaubnis „Über anderen Apps anzeigen“",
        "Bei Genehmigungen erinnern", "Abzeichen + Aktivitätspunkt",
        "Auf Sperrbildschirm ausblenden", "Nach Entsperren wieder da",
        "Systemeinstellungen öffnen", "Ohne Erlaubnis öffnet eine Benachrichtigung die aktuelle Sitzung",
        "Anzeige über anderen Apps erlaubt", "Einklappen", "In Life öffnen", "Schließen",
        "Stumm", "Stumm aus", "Schwebender Assistent ist an",
        "Tippen öffnet die aktuelle Sitzung · Blase lange drücken zum Schließen",
        "Tippen öffnet die aktuelle Sitzung · Overlay erlauben, um die Blase zu sehen",
        "Sitzung öffnen", "Schwebende Life-Blase. Tippen öffnet die aktuelle Sitzung, lange drücken öffnet das Menü.",
        "Schwebender Assistent an", "Schwebender Assistent aus",
        "Stumm — Abzeichen und Punkt ausgeblendet", "Stumm aus",
        "Blase ziehen; sie rastet halb versteckt am Rand ein. Lange drücken zum Einklappen, Schließen oder Stummschalten.",
        "Benachrichtigungserlaubnis", "Hält eine ruhige Benachrichtigung, um die Sitzung zu öffnen oder die Blase zu schließen",
        "Erlauben", "Erlaubt", "Nicht erlaubt"};
    private static final String[] PT = {
        "Assistente flutuante", "Desligado · toque para configurar", "Ligado · bolha visível",
        "Ligado · modo notificação (sem permissão de sobreposição)",
        "Ao mudar para outra app, a bolha do Life fica na margem do ecrã; toque para voltar à sessão atual, sem novo chat.",
        "Mostrar bolha flutuante", "Precisa da permissão do sistema «Mostrar sobre outras apps»",
        "Lembrar aprovações", "Distintivo + ponto de atividade",
        "Ocultar no ecrã de bloqueio", "Volta após desbloquear",
        "Abrir definições do sistema", "Sem a permissão, uma notificação abre a sessão atual",
        "Permitido mostrar sobre outras apps", "Recolher", "Abrir no Life", "Fechar",
        "Silenciar", "Reativar som", "Assistente flutuante ligado",
        "Toque para abrir a sessão atual · pressione a bolha para fechar",
        "Toque para abrir a sessão atual · conceda a permissão para ver a bolha",
        "Abrir sessão", "Bolha flutuante do Life. Toque para abrir a sessão atual, pressione para o menu.",
        "Assistente flutuante ligado", "Assistente flutuante desligado",
        "Silenciado — distintivo e ponto ocultos", "Som reativado",
        "Arraste a bolha; ela cola-se à margem meio escondida. Pressione para recolher, fechar ou silenciar.",
        "Permissão de notificações", "Mantém uma notificação discreta para abrir a sessão ou fechar a bolha",
        "Permitir", "Permitido", "Não permitido"};
    private static final String[] RU = {
        "Плавающий помощник", "Выключено · нажмите для настройки", "Включено · пузырь виден",
        "Включено · режим уведомлений (нет разрешения на оверлей)",
        "При переходе в другое приложение пузырь Life остаётся у края экрана; нажмите, чтобы вернуться к текущему сеансу, без нового чата.",
        "Показывать плавающий пузырь", "Нужно системное разрешение «Поверх других приложений»",
        "Напоминать о подтверждениях", "Значок + точка активности",
        "Скрывать на экране блокировки", "Вернётся после разблокировки",
        "Открыть системные настройки", "Без разрешения текущий сеанс откроет уведомление",
        "Разрешено поверх других приложений", "Свернуть", "Открыть в Life", "Закрыть",
        "Без звука", "Включить звук", "Плавающий помощник включён",
        "Нажмите, чтобы открыть текущий сеанс · долгое нажатие на пузырь — закрыть",
        "Нажмите, чтобы открыть текущий сеанс · разрешите оверлей, чтобы видеть пузырь",
        "Открыть сеанс", "Плавающий пузырь Life. Нажмите для текущего сеанса, долгое нажатие — меню.",
        "Плавающий помощник включён", "Плавающий помощник выключен",
        "Без звука — значок и точка скрыты", "Звук включён",
        "Перетаскивайте пузырь; он прилипнет к краю наполовину скрытым. Долгое нажатие — свернуть, закрыть или выключить звук.",
        "Разрешение на уведомления", "Держит одно тихое уведомление, чтобы открыть сеанс или закрыть пузырь",
        "Разрешить", "Разрешено", "Не разрешено"};
    private static final String[] JA = {
        "フローティングアシスタント", "オフ · タップして設定", "オン · バブル表示中",
        "オン · 通知モード（オーバーレイ未許可）",
        "別のアプリに切り替えても Life のバブルが画面端に残ります。タップすると新しいチャットではなく現在のセッションに戻ります。",
        "フローティングバブルを表示", "システムの「他のアプリの上に表示」許可が必要です",
        "承認時に知らせる", "バッジ + 実行中ドット",
        "ロック画面で隠す", "ロック解除後に戻ります",
        "システム設定を開く", "許可がなくても通知から現在のセッションを開けます",
        "他のアプリの上に表示が許可されています", "収める", "Life で開く", "閉じる",
        "ミュート", "ミュート解除", "フローティングアシスタントがオンです",
        "タップで現在のセッションを開く · バブル長押しで閉じる",
        "タップで現在のセッションを開く · バブル表示にはオーバーレイ許可が必要です",
        "セッションを開く", "Life のフローティングバブル。タップで現在のセッション、長押しでメニュー。",
        "フローティングアシスタントをオンにしました", "フローティングアシスタントをオフにしました",
        "ミュート中 — バッジとドットは非表示", "ミュートを解除しました",
        "バブルはドラッグでき、離すと端に半分収まります。長押しで収める・閉じる・ミュート。",
        "通知の許可", "実行中は控えめな通知を1つ残し、セッションを開く・バブルを閉じることができます",
        "許可する", "許可済み", "未許可"};
    private static final String[] KO = {
        "플로팅 어시스턴트", "꺼짐 · 눌러서 설정", "켜짐 · 버블 표시 중",
        "켜짐 · 알림 모드(오버레이 권한 없음)",
        "다른 앱으로 바꿔도 Life 버블이 화면 가장자리에 남아 있습니다. 누르면 새 채팅이 아닌 현재 세션으로 돌아갑니다.",
        "플로팅 버블 표시", "시스템의 「다른 앱 위에 표시」 권한이 필요합니다",
        "승인 시 알림", "배지 + 실행 점",
        "잠금 화면에서 숨기기", "잠금 해제 후 돌아옵니다",
        "시스템 설정 열기", "권한이 없어도 알림으로 현재 세션을 열 수 있습니다",
        "다른 앱 위에 표시 허용됨", "접기", "Life에서 열기", "닫기",
        "음소거", "음소거 해제", "플로팅 어시스턴트 켜짐",
        "눌러서 현재 세션 열기 · 버블 길게 눌러 닫기",
        "눌러서 현재 세션 열기 · 버블을 보려면 오버레이 권한 허용",
        "세션 열기", "Life 플로팅 버블. 누르면 현재 세션, 길게 누르면 메뉴.",
        "플로팅 어시스턴트 켜짐", "플로팅 어시스턴트 꺼짐",
        "음소거됨 — 배지와 점 숨김", "음소거 해제됨",
        "버블을 끌 수 있고, 놓으면 가장자리에 반쯤 접힙니다. 길게 눌러 접기·닫기·음소거.",
        "알림 권한", "실행 중 조용한 알림 하나를 유지해 세션을 열거나 버블을 닫을 수 있습니다",
        "허용", "허용됨", "허용 안 됨"};
    private static final String[] AR = {
        "المساعد العائم", "متوقف · اضغط للإعداد", "يعمل · الفقاعة ظاهرة",
        "يعمل · وضع الإشعارات (لا إذن للتراكب)",
        "عند الانتقال إلى تطبيق آخر تبقى فقاعة Life عند حافة الشاشة؛ اضغطها للعودة إلى الجلسة الحالية دون محادثة جديدة.",
        "إظهار الفقاعة العائمة", "يحتاج إذن النظام «العرض فوق التطبيقات الأخرى»",
        "التذكير عند الموافقات", "شارة + نقطة نشاط",
        "الإخفاء على شاشة القفل", "يعود بعد إلغاء القفل",
        "فتح إعدادات النظام", "بدون الإذن يفتح إشعارٌ الجلسة الحالية",
        "مسموح بالعرض فوق التطبيقات الأخرى", "طي", "الفتح في Life", "إغلاق",
        "كتم", "إلغاء الكتم", "المساعد العائم يعمل",
        "اضغط لفتح الجلسة الحالية · اضغط مطولًا على الفقاعة للإغلاق",
        "اضغط لفتح الجلسة الحالية · امنح إذن التراكب لرؤية الفقاعة",
        "فتح الجلسة", "فقاعة Life العائمة. اضغط للجلسة الحالية، واضغط مطولًا للقائمة.",
        "تم تشغيل المساعد العائم", "تم إيقاف المساعد العائم",
        "مكتوم — الشارة والنقطة مخفيتان", "أُلغي الكتم",
        "اسحب الفقاعة؛ تلتصق بالحافة نصف مخفية. اضغط مطولًا للطي أو الإغلاق أو الكتم.",
        "إذن الإشعارات", "يحتفظ بإشعار هادئ واحد لفتح الجلسة أو إغلاق الفقاعة",
        "سماح", "مسموح", "غير مسموح"};
    private static final String[] HI = {
        "फ़्लोटिंग असिस्टेंट", "बंद · सेटअप के लिए दबाएँ", "चालू · बबल दिख रहा है",
        "चालू · नोटिफ़िकेशन मोड (ओवरले अनुमति नहीं)",
        "दूसरे ऐप पर जाने पर भी Life बबल स्क्रीन किनारे रहता है; दबाने पर नई चैट नहीं, वर्तमान सेशन खुलता है।",
        "फ़्लोटिंग बबल दिखाएँ", "सिस्टम की «अन्य ऐप्स के ऊपर दिखाएँ» अनुमति चाहिए",
        "मंज़ूरी पर याद दिलाएँ", "बैज + रनिंग डॉट",
        "लॉक स्क्रीन पर छिपाएँ", "अनलॉक के बाद लौटेगा",
        "सिस्टम सेटिंग खोलें", "अनुमति न हो तो भी नोटिफ़िकेशन से वर्तमान सेशन खुलेगा",
        "अन्य ऐप्स के ऊपर दिखाने की अनुमति है", "समेटें", "Life में खोलें", "बंद करें",
        "म्यूट", "म्यूट हटाएँ", "फ़्लोटिंग असिस्टेंट चालू है",
        "वर्तमान सेशन खोलने के लिए दबाएँ · बंद करने के लिए बबल देर तक दबाएँ",
        "वर्तमान सेशन खोलने के लिए दबाएँ · बबल के लिए ओवरले अनुमति दें",
        "सेशन खोलें", "Life फ़्लोटिंग बबल। दबाएँ तो वर्तमान सेशन, देर तक दबाएँ तो मेनू।",
        "फ़्लोटिंग असिस्टेंट चालू", "फ़्लोटिंग असिस्टेंट बंद",
        "म्यूट — बैज और डॉट छिपे हैं", "म्यूट हटाया गया",
        "बबल खींच सकते हैं; छोड़ने पर किनारे आधा छिपकर चिपकता है। देर तक दबाकर समेटें, बंद या म्यूट करें।",
        "नोटिफ़िकेशन अनुमति", "चलते समय एक शांत नोटिफ़िकेशन रहता है, जिससे सेशन खोलें या बबल बंद करें",
        "अनुमति दें", "अनुमति है", "अनुमति नहीं"};
    private static final String[] ID = {
        "Asisten melayang", "Mati · ketuk untuk mengatur", "Hidup · gelembung tampil",
        "Hidup · mode notifikasi (izin overlay belum diberikan)",
        "Saat beralih ke aplikasi lain, gelembung Life tetap di tepi layar; ketuk untuk kembali ke sesi saat ini, bukan obrolan baru.",
        "Tampilkan gelembung melayang", "Butuh izin sistem \"Tampilkan di atas aplikasi lain\"",
        "Ingatkan saat persetujuan", "Lencana + titik aktivitas",
        "Sembunyikan di layar kunci", "Kembali setelah dibuka",
        "Buka pengaturan sistem", "Tanpa izin, notifikasi tetap membuka sesi saat ini",
        "Diizinkan tampil di atas aplikasi lain", "Ciutkan", "Buka di Life", "Tutup",
        "Bisukan", "Bunyikan", "Asisten melayang hidup",
        "Ketuk untuk membuka sesi saat ini · tekan lama gelembung untuk menutup",
        "Ketuk untuk membuka sesi saat ini · beri izin overlay untuk melihat gelembung",
        "Buka sesi", "Gelembung melayang Life. Ketuk untuk sesi saat ini, tekan lama untuk menu.",
        "Asisten melayang hidup", "Asisten melayang mati",
        "Dibisukan — lencana dan titik disembunyikan", "Suara dihidupkan",
        "Seret gelembung; ia menempel setengah tersembunyi di tepi. Tekan lama untuk menciutkan, menutup, atau membisukan.",
        "Izin notifikasi", "Menyimpan satu notifikasi tenang untuk membuka sesi atau menutup gelembung",
        "Izinkan", "Diizinkan", "Tidak diizinkan"};
    private static final String[] VI = {
        "Trợ lý nổi", "Tắt · chạm để cài đặt", "Bật · bong bóng đang hiện",
        "Bật · chế độ thông báo (chưa cấp quyền phủ)",
        "Khi chuyển sang ứng dụng khác, bong bóng Life vẫn ở mép màn hình; chạm để quay lại phiên hiện tại, không tạo trò chuyện mới.",
        "Hiện bong bóng nổi", "Cần quyền hệ thống «Hiển thị trên ứng dụng khác»",
        "Nhắc khi cần phê duyệt", "Huy hiệu + chấm hoạt động",
        "Ẩn trên màn hình khoá", "Hiện lại sau khi mở khoá",
        "Mở cài đặt hệ thống", "Không có quyền vẫn mở phiên hiện tại bằng thông báo",
        "Đã cho phép hiển thị trên ứng dụng khác", "Thu gọn", "Mở trong Life", "Đóng",
        "Tắt tiếng", "Bật tiếng", "Trợ lý nổi đang bật",
        "Chạm để mở phiên hiện tại · nhấn giữ bong bóng để đóng",
        "Chạm để mở phiên hiện tại · cấp quyền phủ để thấy bong bóng",
        "Mở phiên", "Bong bóng nổi Life. Chạm để mở phiên hiện tại, nhấn giữ để mở menu.",
        "Đã bật trợ lý nổi", "Đã tắt trợ lý nổi",
        "Đã tắt tiếng — huy hiệu và chấm đã ẩn", "Đã bật tiếng",
        "Kéo bong bóng; thả ra nó dính vào mép, ẩn một nửa. Nhấn giữ để thu gọn, đóng hoặc tắt tiếng.",
        "Quyền thông báo", "Giữ một thông báo yên lặng để mở phiên hoặc đóng bong bóng",
        "Cho phép", "Đã cho phép", "Chưa cho phép"};
    private static final String[] TH = {
        "ผู้ช่วยลอย", "ปิด · แตะเพื่อตั้งค่า", "เปิด · ฟองกำลังแสดง",
        "เปิด · โหมดการแจ้งเตือน (ยังไม่ได้อนุญาตให้แสดงทับ)",
        "เมื่อสลับไปแอปอื่น ฟอง Life ยังอยู่ขอบจอ แตะเพื่อกลับไปเซสชันปัจจุบัน ไม่สร้างแชทใหม่",
        "แสดงฟองลอย", "ต้องได้รับอนุญาตจากระบบ «แสดงทับแอปอื่น»",
        "เตือนเมื่อต้องอนุมัติ", "ป้าย + จุดแสดงสถานะ",
        "ซ่อนบนหน้าจอล็อก", "กลับมาหลังปลดล็อก",
        "เปิดการตั้งค่าระบบ", "ไม่มีสิทธิ์ก็เปิดเซสชันปัจจุบันจากการแจ้งเตือนได้",
        "อนุญาตให้แสดงทับแอปอื่นแล้ว", "ย่อ", "เปิดใน Life", "ปิด",
        "ปิดเสียง", "เปิดเสียง", "ผู้ช่วยลอยเปิดอยู่",
        "แตะเพื่อเปิดเซสชันปัจจุบัน · กดฟองค้างเพื่อปิด",
        "แตะเพื่อเปิดเซสชันปัจจุบัน · อนุญาตให้แสดงทับเพื่อเห็นฟอง",
        "เปิดเซสชัน", "ฟองลอย Life แตะเพื่อเปิดเซสชันปัจจุบัน กดค้างเพื่อเปิดเมนู",
        "เปิดผู้ช่วยลอยแล้ว", "ปิดผู้ช่วยลอยแล้ว",
        "ปิดเสียงแล้ว — ซ่อนป้ายและจุด", "เปิดเสียงแล้ว",
        "ลากฟองได้ ปล่อยแล้วจะติดขอบแบบซ่อนครึ่งหนึ่ง กดค้างเพื่อย่อ ปิด หรือปิดเสียง",
        "สิทธิ์การแจ้งเตือน", "คงการแจ้งเตือนเงียบหนึ่งรายการเพื่อเปิดเซสชันหรือปิดฟอง",
        "อนุญาต", "อนุญาตแล้ว", "ยังไม่อนุญาต"};
    private static final String[] TR = {
        "Yüzen asistan", "Kapalı · kurmak için dokunun", "Açık · baloncuk görünüyor",
        "Açık · bildirim modu (üzerine çizme izni yok)",
        "Başka uygulamaya geçseniz de Life baloncuğu ekran kenarında kalır; dokununca yeni sohbet değil, geçerli oturum açılır.",
        "Yüzen baloncuğu göster", "Sistemin \"Diğer uygulamaların üzerinde göster\" izni gerekir",
        "Onaylarda hatırlat", "Rozet + etkinlik noktası",
        "Kilit ekranında gizle", "Kilidi açınca geri gelir",
        "Sistem ayarlarını aç", "İzin olmasa da bildirim geçerli oturumu açar",
        "Diğer uygulamaların üzerinde gösterime izin verildi", "Daralt", "Life'ta aç", "Kapat",
        "Sessize al", "Sesi aç", "Yüzen asistan açık",
        "Geçerli oturumu açmak için dokunun · kapatmak için baloncuğu basılı tutun",
        "Geçerli oturumu açmak için dokunun · baloncuk için üzerine çizme izni verin",
        "Oturumu aç", "Life yüzen baloncuğu. Dokununca geçerli oturum, basılı tutunca menü.",
        "Yüzen asistan açıldı", "Yüzen asistan kapatıldı",
        "Sessize alındı — rozet ve nokta gizli", "Ses açıldı",
        "Baloncuğu sürükleyin; kenara yarı gizli yapışır. Daraltmak, kapatmak veya sessize almak için basılı tutun.",
        "Bildirim izni", "Oturumu açmak veya baloncuğu kapatmak için sessiz bir bildirim tutar",
        "İzin ver", "İzin verildi", "İzin verilmedi"};
}
