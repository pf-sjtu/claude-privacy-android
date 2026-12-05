package dev.phoneroot.claudeprivacy;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** Private local records. No call accepts free-form event text or arguments. */
public final class PrivacyLog implements AutoCloseable {
    private static final String EVENTS = "privacy_events";
    private static final String SETTINGS = "privacy_log_settings";
    private static final long DAY_MILLIS = 86_400_000L;
    private static final int DEFAULT_DAYS = 30;
    private static final int MAX_RESULTS = 300;

    public enum Kind {
        PERMISSION("权限", "Android"),
        LOCATION("定位", "Android"),
        CALENDAR("日历", "Android"),
        MICROPHONE("麦克风", "Android"),
        NOTIFICATION("通知", "Android"),
        MEDIA_ACCESS("媒体访问", "Android"),
        MEDIA_SOURCE_DOCUMENT("系统选择器返回文件", "文件来源"),
        MEDIA_SOURCE_CONTENT("其他应用返回文件", "文件来源"),
        HEALTH("健康", "Android"),
        PHOTO("照片净化", "文件交接"),
        VIDEO("视频净化", "文件交接"),
        VIDEO_MUTED("视频音轨移除", "文件交接"),
        DIAGNOSTIC("诊断连接", "Claude 进程"),
        MODULE("模块", "Claude 进程"),
        UPDATE("Claude 版本变化", "版本检查"),
        COVERAGE("观察点不可用", "Claude 进程"),
        ANDROID_ID("Android ID", "Android API"),
        NETWORK_INTERFACE("本地接口地址", "Android API"),
        SIM("SIM 国家与运营商", "Android API"),
        APP_LIST("应用列表查询", "Android API"),
        SIFT("Sift 风控", "TLS 尝试"),
        SEGMENT("Segment 分析入口", "TLS 尝试"),
        SENTRY("Sentry 诊断入口", "TLS 尝试"),
        FIREBASE("Firebase 安装与推送", "TLS 尝试"),
        FIRST_PARTY("Claude 共享业务主机", "TLS 尝试"),
        FIRST_PARTY_EVENT("第一方事件路由", "URL 构造"),
        DOCUMENT("文档内部元数据", "文件交接"),
        FIRST_PARTY_REQUEST("第一方行为事件", "请求提交"),
        FP_BATCH("第一方事件批次", "第一方批次字段"),
        FP_PRODUCT("第一方产品分析", "第一方批次字段"),
        FP_METRIC("第一方健康度量", "第一方批次字段"),
        FP_EXPERIMENT("第一方实验事件", "第一方批次字段"),
        FP_FEATURE("第一方功能评估", "第一方批次字段"),
        FP_LAYOUT("第一方窗口布局", "第一方批次字段"),
        FP_ACCOUNT("第一方批次 · 账号标识", "第一方批次字段"),
        FP_ORGANIZATION("第一方批次 · 组织标识", "第一方批次字段"),
        FP_ANONYMOUS("第一方批次 · 匿名标识", "第一方批次字段"),
        FP_SESSION("第一方批次 · 会话标识", "第一方批次字段"),
        FP_CONVERSATION("第一方批次 · 对话标识", "第一方批次字段"),
        FP_DEVICE("第一方批次 · 设备标识", "第一方批次字段"),
        FP_MODEL("第一方批次 · 设备型号", "第一方批次字段"),
        FP_PROPERTIES("第一方批次 · 产品分析属性", "第一方批次字段"),
        FP_EXPERIMENT_UNIT("第一方批次 · 实验分组标识", "第一方批次字段"),
        FP_SCAN_LIMIT("第一方批次 · 字段扫描达到上限", "第一方批次字段"),
        FP_EVENT_UNKNOWN("第一方批次 · 事件类型未归类", "第一方批次字段"),
        SEGMENT_REQUEST("Segment 批量事件", "请求提交"),
        SIFT_REQUEST("Sift 风控事件", "请求提交"),
        SIFT_ID("Sift · Android ID", "序列化"),
        SIFT_RADIO("Sift · SIM 或运营商", "序列化"),
        SIFT_BUILD("Sift · 型号或构建信息", "序列化"),
        SIFT_ADDRESSES("Sift · 本地接口地址", "序列化"),
        SIFT_APPS("Sift · 可见应用", "序列化"),
        SIFT_BATCH("Sift 上传批次", "上传批次序列化"),
        SIFT_BATCH_ID("Sift 批次 · Android ID", "上传批次序列化"),
        SIFT_BATCH_RADIO("Sift 批次 · SIM 或运营商", "上传批次序列化"),
        SIFT_BATCH_BUILD("Sift 批次 · 型号或构建信息", "上传批次序列化"),
        SIFT_BATCH_ADDRESSES("Sift 批次 · 本地接口地址", "上传批次序列化"),
        SIFT_BATCH_APPS("Sift 批次 · 可见应用", "上传批次序列化"),
        SIFT_BATCH_APPS_EMPTY("Sift 批次 · 未填充应用列表", "上传批次序列化"),
        FIREBASE_INSTALL("Firebase 安装服务", "TLS 尝试"),
        FIREBASE_PUSH("Firebase 推送注册服务", "TLS 尝试"),
        FID_CREATE("Firebase 安装注册路由", "URL 构造"),
        FID_REFRESH("Firebase 安装凭据刷新路由", "URL 构造"),
        FCM_TOPIC("Firebase 推送主题路由", "URL 构造"),
        FCM_TOKEN("Firebase Messaging 取令牌", "SDK 调用"),
        SIFT_BODY_ENCODED("Sift 压缩请求体已关联", "请求体交接"),
        SIFT_BODY_LINKED("Sift 框架请求体已关联", "请求体对象"),
        SIFT_DIRECT_POST("Sift 请求已关联至接收主机", "请求提交"),
        SIFT_HTTP_2XX("Sift 同一交换收到 2xx", "HTTP 回执"),
        SIFT_HTTP_OTHER("Sift 同一交换收到非 2xx", "HTTP 回执"),
        SIFT_HTTP_ADDRESSES("Sift 有回执 · 本地接口地址", "HTTP 回执"),
        SIFT_HTTP_BUILD("Sift 有回执 · 型号或构建", "HTTP 回执"),
        SIFT_HTTP_ID("Sift 有回执 · Android ID", "HTTP 回执"),
        SIFT_HTTP_RADIO("Sift 有回执 · SIM 或运营商", "HTTP 回执"),
        SIFT_HTTP_APPS("Sift 有回执 · 应用列表", "HTTP 回执"),
        SIFT_SDK_SUBMIT("Sift 批次进入 SDK 发送方法", "SDK 发送"),
        SIFT_SDK_NO_STATUS("Sift SDK 执行结束未返回 HTTP 状态", "SDK 回执"),
        SIFT_SDK_HTTP_2XX("Sift SDK 回调返回 2xx", "SDK 回执"),
        SIFT_SDK_HTTP_OTHER("Sift SDK 回调返回非 2xx", "SDK 回执"),
        SIFT_SDK_HTTP_ADDRESSES("Sift SDK 返回 2xx · 本地接口地址", "SDK 回执"),
        SIFT_SDK_HTTP_BUILD("Sift SDK 返回 2xx · 型号或构建", "SDK 回执"),
        SIFT_SDK_HTTP_ID("Sift SDK 返回 2xx · Android ID", "SDK 回执"),
        SIFT_SDK_HTTP_RADIO("Sift SDK 返回 2xx · SIM 或运营商", "SDK 回执"),
        SIFT_SDK_HTTP_APPS("Sift SDK 返回 2xx · 应用列表", "SDK 回执"),
        FCM_TOKEN_CACHE_PATH("Firebase 使用缓存令牌路径", "SDK 调用"),
        FCM_TOKEN_REFRESH_PATH("Firebase 进入令牌刷新路径", "SDK 调用"),
        FCM_TOKEN_FAILED("Firebase 取令牌未完成", "SDK 调用"),
        FCM_NEW_TOKEN_CALLBACK("Claude 收到令牌更新回调", "SDK 回调"),
        FCM_MESSAGE_RECEIVED("Claude 推送服务收到消息", "SDK 回调"),
        PUSH_BINDING_BUILD("Claude 构造推送频道注册", "请求构造"),
        PUSH_BINDING_SERIALIZED("Claude 推送频道注册已序列化", "组织绑定序列化"),
        PUSH_BINDING_REQUEST("Claude 推送频道注册", "请求提交"),
        PUSH_BINDING_PROTOCOL("Claude 推送频道注册头交给协议层", "协议层"),
        PUSH_BINDING_HTTP_2XX("Claude 推送频道注册收到 2xx", "HTTP 回执"),
        PUSH_BINDING_HTTP_OTHER("Claude 推送频道注册收到非 2xx", "HTTP 回执");

        private final String label;
        private final String layer;

        Kind(String label, String layer) {
            this.label = label;
            this.layer = layer;
        }

        public String label() {
            return label;
        }

        public String layer() {
            return layer;
        }
    }

    public enum Outcome {
        ALLOWED("已允许"),
        BLOCKED("已拦截"),
        SUCCEEDED("成功"),
        FAILED("失败"),
        UNAVAILABLE("不可用"),
        ENABLED("已开启"),
        DISABLED("已关闭"),
        OBSERVED("已观察"),
        CHANGED("已变化"),
        FOREGROUND("进入前台"),
        BACKGROUND("进入后台");

        private final String label;

        Outcome(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public enum Status {
        HANDLED("已处理", 1), INFO("运行记录", 0),
        REVIEW("待核验", 2), RISK("需要关注", 3);
        public final String label;
        public final int level;
        Status(String label, int level) { this.label = label; this.level = level; }
    }

    public static Status status(Kind kind, Outcome result) {
        if (result == Outcome.BLOCKED || ((kind == Kind.PHOTO || kind == Kind.VIDEO
                || kind == Kind.VIDEO_MUTED || kind == Kind.DOCUMENT)
                && result == Outcome.SUCCEEDED)) return Status.HANDLED;
        if (result == Outcome.OBSERVED) {
            switch (kind) {
                case SIFT_HTTP_ADDRESSES: case SIFT_HTTP_BUILD: case SIFT_HTTP_ID:
                case SIFT_HTTP_RADIO: case SIFT_HTTP_APPS:
                case SIFT_SDK_HTTP_ADDRESSES: case SIFT_SDK_HTTP_BUILD: case SIFT_SDK_HTTP_ID:
                case SIFT_SDK_HTTP_RADIO: case SIFT_SDK_HTTP_APPS:
                    return Status.RISK;
                default: break;
            }
        }
        if (kind == Kind.COVERAGE || kind == Kind.DOCUMENT
                || (result == Outcome.FAILED && (kind == Kind.PHOTO || kind == Kind.VIDEO || kind == Kind.VIDEO_MUTED
                    || kind == Kind.MEDIA_ACCESS))) return Status.RISK;
        if (result == Outcome.CHANGED || result == Outcome.OBSERVED) return Status.REVIEW;
        return Status.INFO;
    }

    public static String evidence(Kind kind, Outcome result) {
        if (isFirstPartyEvidence(kind)) {
            if (result == Outcome.BLOCKED) return "该字段类别或事件类型所在的同一个编码请求体，被精确第一方规则在本机拒绝。";
            return "已核验事件结构里的字段类别或事件类型进入编码后的批次。未记录字段值，未确认发送。";
        }
        if (kind == Kind.ANDROID_ID || kind == Kind.NETWORK_INTERFACE
                || kind == Kind.SIM || kind == Kind.APP_LIST) return "观察到 API 调用；返回值、事件字段和传输未核验。";
        if (kind == Kind.FIRST_PARTY_EVENT) return "观察到已知事件 URL 构造；负载与是否发送未核验。";
        if (kind == Kind.FIRST_PARTY) return "共享业务主机的握手尝试；无法区分业务和遥测。";
        if (kind == Kind.DOCUMENT && result == Outcome.SUCCEEDED)
            return "已生成重建 PDF 或提取正文的副本；可见页面内容仍保留。";
        if (kind == Kind.DOCUMENT && result == Outcome.OBSERVED) return "旧版本文档保留原内部元数据；未核验上传。";
        if (kind == Kind.UPDATE) return "Claude 已更新，请复测观察点和防护入口。";
        if (kind == Kind.COVERAGE) return "有观察点安装失败、运行时形状不匹配或版本尚未核验。可查看覆盖面板与相关运行日志。";
        if (result == Outcome.BLOCKED && (kind == Kind.SENTRY || kind == Kind.SEGMENT
                || kind == Kind.FIREBASE || kind == Kind.FIREBASE_INSTALL || kind == Kind.FIREBASE_PUSH
                || kind == Kind.FIRST_PARTY_REQUEST
                || kind == Kind.SEGMENT_REQUEST || kind == Kind.PUSH_BINDING_REQUEST))
            return "精确匹配的连接或请求被本机拒绝。";
        if ("TLS 尝试".equals(kind.layer())) return "已知主机的握手尝试；发送状态和接收端内容未核验。";
        if ("序列化".equals(kind.layer())) return "Sift 单条事件序列化时字段非空。这个阶段也用于本地去重。";
        if (kind == Kind.SIFT_BATCH_APPS_EMPTY) return "这次核对的设备条目没有非空应用列表；不能推广到其他批次。";
        if (kind == Kind.SIFT_BODY_ENCODED) return "Sift 外层上传批次已关联到交给请求构建器的压缩对象。";
        if (kind == Kind.SIFT_BODY_LINKED) return "同一个框架请求体对象包含 Sift 上传批次；尚无发送或回执证据。";
        if (kind == Kind.SIFT_SDK_SUBMIT) return "同一压缩体进入 Sift SDK 发送方法；网络交换是否开始待核验。";
        if (kind == Kind.SIFT_SDK_NO_STATUS) return "已关联 SDK 调用结束，但未取得有效 HTTP 状态。";
        if ("SDK 回执".equals(kind.layer())) return "该 SDK 调用返回 HTTP 状态。接收端的处理与留存仍待核验。";
        if ("HTTP 回执".equals(kind.layer())) return "同一请求和网络交换在客户端返回 HTTP 回执；未读取响应内容，服务器留存未知。";
        if ("上传批次序列化".equals(kind.layer())) return "在 Sift 外层上传批次序列化期间观察到。未记录值，也未核验是否发出或到达。";
        if (kind == Kind.FID_CREATE || kind == Kind.FID_REFRESH || kind == Kind.FCM_TOPIC) {
            return "观察到精确的 Firebase 路由构造；未记录标识，也未核验发出或绑定。";
        }
        if (kind == Kind.FCM_TOKEN) return "应用调用 SDK 获取令牌。可能命中现有缓存，未读取或记录令牌值。";
        if (kind == Kind.FCM_TOKEN_CACHE_PATH) return "SDK 判定已有令牌可用。此调用没有进入 SDK 的注册分支。";
        if (kind == Kind.FCM_TOKEN_REFRESH_PATH) return "SDK 判定需要刷新，可能复用正在进行的任务。此记录不证明新注册。";
        if (kind == Kind.FCM_NEW_TOKEN_CALLBACK) return "消息服务收到令牌更新回调。账号绑定结果另行记录。";
        if (kind == Kind.FCM_MESSAGE_RECEIVED) return "消息到达 Claude 服务。Android 实际展示状态需另查。";
        if (kind == Kind.PUSH_BINDING_SERIALIZED)
            return "已核验的注册结构包含令牌、通知授权、设备形态、时区等字段。未记录字段值。";
        if ("请求提交".equals(kind.layer())) return "已匹配请求链入口；未记录请求正文，接收侧结果未知。";
        if (kind == Kind.DIAGNOSTIC && result == Outcome.OBSERVED) return "指定诊断主机的握手尝试；本模块未在此处拒绝。";
        if (kind == Kind.DIAGNOSTIC && result == Outcome.BLOCKED) return "指定诊断连接被本机规则拒绝。";
        if ((kind == Kind.PHOTO || kind == Kind.VIDEO) && result == Outcome.SUCCEEDED) return "已生成净化副本；画面和声音中的信息仍保留。";
        if (kind == Kind.VIDEO_MUTED && result == Outcome.SUCCEEDED)
            return "副本的视频轨道已重新编码，已验证无音轨。画面中可见的信息仍保留。";
        if (result == Outcome.FAILED && status(kind, result) == Status.RISK) return "处理未完成；该流程取消交付。";
        return "";
    }

    static boolean isFirstPartyEvidence(Kind kind) {
        return kind.name().startsWith("FP_");
    }

    public static final class Entry {
        public final long timestampMillis;
        public final Kind kind;
        public final Outcome outcome;
        public final long claudeVersion;

        Entry(long timestampMillis, Kind kind, Outcome outcome, long claudeVersion) {
            this.timestampMillis = timestampMillis;
            this.kind = kind;
            this.outcome = outcome;
            this.claudeVersion = claudeVersion;
        }
    }

    private final Store store;
    private final Context context;

    public PrivacyLog(Context context) {
        this.context = context.getApplicationContext();
        store = new Store(this.context);
    }

    public void add(Kind kind, Outcome outcome) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(outcome, "outcome");
        long version = installedVersion(context);
        long timestamp = System.currentTimeMillis();
        SQLiteDatabase db = store.getWritableDatabase();
        db.beginTransactionNonExclusive();
        try {
            prune(db, timestamp);
            ContentValues row = new ContentValues(4);
            row.put("timestamp_ms", timestamp);
            row.put("kind", kind.name());
            row.put("outcome", outcome.name());
            row.put("claude_version", version);
            db.insertOrThrow(EVENTS, null, row);
            db.execSQL("DELETE FROM privacy_events WHERE _id IN (SELECT _id FROM privacy_events ORDER BY _id DESC LIMIT -1 OFFSET 10000)");
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        PrivacyAlerts.maybePost(context, kind, outcome);
    }

    public static long installedVersion(Context context) {
        return packageVersion(context, GuardSettings.APP);
    }

    static long packageVersion(Context context, String name) {
        try {
            android.content.pm.PackageInfo info = context.getPackageManager().getPackageInfo(name, 0);
            // The pinned build stub predates this public API, which exists on our minimum Android.
            return (Long) android.content.pm.PackageInfo.class.getMethod("getLongVersionCode").invoke(info);
        } catch (android.content.pm.PackageManager.NameNotFoundException
                | ReflectiveOperationException ignored) {
            return 0;
        }
    }

    /** The bounds are inclusive. Zero leaves that bound open, and null selects all kinds. */
    public List<Entry> list(long startMillis, long endMillis, Kind kind, String query) {
        return list(startMillis, endMillis, kind, null, query);
    }

    public List<Entry> list(long startMillis, long endMillis, Kind kind, Status status, String query) {
        return readRows(startMillis, endMillis, kind, status, query, MAX_RESULTS);
    }

    List<Entry> exportRows(long startMillis, long endMillis, Kind kind, Status status, String query) {
        return readRows(startMillis, endMillis, kind, status, query, 10000);
    }

    private List<Entry> readRows(long startMillis, long endMillis, Kind kind, Status status,
                                 String query, int limit) {
        SQLiteDatabase db = store.getWritableDatabase();
        db.beginTransactionNonExclusive();
        try {
            long cutoff = cutoff(System.currentTimeMillis(), readRetentionDays(db));
            deleteBefore(db, cutoff);
            List<Entry> entries = list(db, Math.max(startMillis, cutoff), endMillis, kind, status, query, limit);
            db.setTransactionSuccessful();
            return entries;
        } finally {
            db.endTransaction();
        }
    }

    private static List<Entry> list(SQLiteDatabase db, long oldest, long endMillis, Kind kind,
                                    Status status, String query, int limit) {
        if (endMillis != 0 && endMillis < oldest) {
            return Collections.emptyList();
        }

        StringBuilder where = new StringBuilder("timestamp_ms >= ?");
        List<String> args = new ArrayList<>();
        args.add(Long.toString(oldest));
        if (endMillis != 0) {
            where.append(" AND timestamp_ms <= ?");
            args.add(Long.toString(endMillis));
        }
        if (kind != null) {
            where.append(" AND kind = ?");
            args.add(kind.name());
        }
        if (!appendSearch(where, args, kind, status, query)) {
            return Collections.emptyList();
        }

        List<Entry> entries = new ArrayList<>();
        try (Cursor rows = db.query(EVENTS, new String[]{"timestamp_ms", "kind", "outcome", "claude_version"},
                where.toString(), args.toArray(new String[0]), null, null,
                "timestamp_ms DESC, _id DESC", Integer.toString(limit))) {
            while (rows.moveToNext()) {
                entries.add(new Entry(rows.getLong(0), Kind.valueOf(rows.getString(1)),
                        Outcome.valueOf(rows.getString(2)), rows.getLong(3)));
            }
        }
        return entries;
    }

    public void clear() {
        store.getWritableDatabase().delete(EVENTS, null, null);
    }

    public void setRetentionDays(int days) {
        requireRetentionDays(days);
        SQLiteDatabase db = store.getWritableDatabase();
        db.beginTransactionNonExclusive();
        try {
            ContentValues setting = new ContentValues(1);
            setting.put("retention_days", days);
            db.update(SETTINGS, setting, "_id = 1", null);
            prune(db, System.currentTimeMillis());
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public int getRetentionDays() {
        return readRetentionDays(store.getReadableDatabase());
    }

    public int prune() {
        SQLiteDatabase db = store.getWritableDatabase();
        db.beginTransactionNonExclusive();
        try {
            int deleted = prune(db, System.currentTimeMillis());
            db.setTransactionSuccessful();
            return deleted;
        } finally {
            db.endTransaction();
        }
    }

    @Override
    public void close() {
        store.close();
    }

    private static int readRetentionDays(SQLiteDatabase db) {
        try (Cursor row = db.query(SETTINGS, new String[]{"retention_days"}, "_id = 1",
                null, null, null, null)) {
            if (!row.moveToFirst()) {
                throw new IllegalStateException("Log retention setting is missing");
            }
            return row.getInt(0);
        }
    }

    private static int prune(SQLiteDatabase db, long timestampMillis) {
        return deleteBefore(db, cutoff(timestampMillis, readRetentionDays(db)));
    }

    private static int deleteBefore(SQLiteDatabase db, long oldest) {
        return db.delete(EVENTS, "timestamp_ms < ?", new String[]{Long.toString(oldest)});
    }

    static long cutoff(long timestampMillis, int days) {
        requireRetentionDays(days);
        return timestampMillis - days * DAY_MILLIS;
    }

    private static void requireRetentionDays(int days) {
        if (days < 1 || days > 90) {
            throw new IllegalArgumentException("Log retention must be between 1 and 90 days");
        }
    }

    private static boolean appendSearch(StringBuilder where, List<String> args, Kind selectedKind,
                                        Status selectedStatus, String query) {
        if (selectedStatus == null && (query == null || query.trim().isEmpty())) {
            return true;
        }
        String[] tokens = searchTokens(query == null ? "" : query);
        StringBuilder matches = new StringBuilder();
        for (Kind kind : Kind.values()) {
            if (selectedKind != null && kind != selectedKind) {
                continue;
            }
            for (Outcome outcome : Outcome.values()) {
                if ((selectedStatus != null && status(kind, outcome) != selectedStatus)
                        || !matchesSearch(kind, outcome, tokens)) {
                    continue;
                }
                if (matches.length() != 0) {
                    matches.append(" OR ");
                }
                matches.append("(kind = ? AND outcome = ?)");
                args.add(kind.name());
                args.add(outcome.name());
            }
        }
        if (matches.length() == 0) {
            return false;
        }
        where.append(" AND (").append(matches).append(")");
        return true;
    }

    static boolean matchesSearch(Kind kind, Outcome outcome, String query) {
        return matchesSearch(kind, outcome, searchTokens(query));
    }

    private static String[] searchTokens(String query) {
        return query.trim().toLowerCase(Locale.ROOT).split("\\s+");
    }

    private static boolean matchesSearch(Kind kind, Outcome outcome, String[] tokens) {
        String searchable = (kind.name() + " " + kind.label() + " " + kind.layer() + " "
                + outcome.name() + " " + outcome.label() + " " + status(kind, outcome).label
                + " " + evidence(kind, outcome)).toLowerCase(Locale.ROOT);
        for (String token : tokens) {
            if (!searchable.contains(token)) {
                return false;
            }
        }
        return true;
    }

    private static final class Store extends SQLiteOpenHelper {
        Store(Context context) {
            super(context, "privacy_log.db", null, 2);
        }

        @Override
        public void onCreate(SQLiteDatabase db) {
            db.execSQL("CREATE TABLE " + EVENTS + " (_id INTEGER PRIMARY KEY, "
                    + "timestamp_ms INTEGER NOT NULL, kind TEXT NOT NULL, outcome TEXT NOT NULL, claude_version INTEGER NOT NULL DEFAULT 0)");
            db.execSQL("CREATE INDEX privacy_event_time ON " + EVENTS + " (timestamp_ms)");
            db.execSQL("CREATE TABLE " + SETTINGS + " (_id INTEGER PRIMARY KEY CHECK (_id = 1), "
                    + "retention_days INTEGER NOT NULL CHECK (retention_days BETWEEN 1 AND 90))");
            db.execSQL("INSERT INTO " + SETTINGS + " (_id, retention_days) VALUES (1, " + DEFAULT_DAYS + ")");
        }

        @Override
        public void onUpgrade(SQLiteDatabase db, int from, int to) {
            if (from == 1 && to == 2) {
                db.execSQL("ALTER TABLE " + EVENTS + " ADD COLUMN claude_version INTEGER NOT NULL DEFAULT 0");
                return;
            }
            throw new IllegalStateException("Unexpected privacy log schema");
        }
    }
}
