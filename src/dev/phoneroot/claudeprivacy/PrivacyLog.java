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
    static final int MAX_RESULTS = 300;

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
        DEVICE_APP_SEARCH("设备工具搜索本机应用", "应用读取"),
        DEVICE_APP_USAGE("设备工具读取应用使用时间", "应用读取"),
        DEVICE_STATUS_BATTERY("设备状态工具 · 电池和充电", "工具结果"),
        DEVICE_STATUS_DEVICE("设备状态工具 · 机型和系统信息", "工具结果"),
        DEVICE_STATUS_MEMORY("设备状态工具 · 内存状态", "工具结果"),
        DEVICE_STATUS_STORAGE("设备状态工具 · 存储空间", "工具结果"),
        DEVICE_STATUS_THERMAL("设备状态工具 · 设备温度与热状态", "工具结果"),
        DEVICE_SETTINGS_APPS("应用设置工具 · 应用匹配与运行状态", "工具结果"),
        DEVICE_SETTINGS_POWER("应用设置工具 · 应用省电与后台限制", "工具结果"),
        DEVICE_SETTINGS_DATA("应用设置工具 · 省流量设置", "工具结果"),
        DEVICE_SETTINGS_NOTIFICATIONS("应用设置工具 · 应用通知与勿扰状态", "工具结果"),
        DEVICE_SETTINGS_PERMISSIONS("应用设置工具 · 应用权限详情", "工具结果"),
        DEVICE_USAGE_APPS("应用用量工具 · 应用名单和安装记录", "工具结果"),
        DEVICE_USAGE_ACTIVITY("应用用量工具 · 应用使用时长与历史", "工具结果"),
        DEVICE_USAGE_TRAFFIC("应用用量工具 · 流量统计", "工具结果"),
        DEVICE_USAGE_STORAGE("应用用量工具 · 应用与媒体占用空间", "工具结果"),
        DEVICE_USAGE_NOTIFICATIONS("应用用量工具 · 通知统计", "工具结果"),
        DEVICE_USAGE_OVERNIGHT("应用用量工具 · 夜间活动", "工具结果"),
        DEVICE_USAGE_POWER("应用用量工具 · 应用电池优化状态", "工具结果"),
        DEVICE_USAGE_ACCESS("应用用量工具 · 使用情况访问授权状态", "工具结果"),
        CLIPBOARD_SUGGESTION("剪贴板类型自动检查", "剪贴板"),
        CLIPBOARD_REPORTS("内嵌网页复制与粘贴统计", "行为记录"),
        USER_TIME_ZONE_SETTING("调整 Claude 用户时间时区", "本机设置"),
        USER_TIME_ZONE_APPLIED("用户时间工具已使用所选时区", "工具结果"),
        USER_TIME_ZONE_PHONE("用户时间工具使用手机时区", "工具结果"),
        CHAT_TIME_ZONE_APPLIED("聊天请求已写入所选时区", "请求编码"),
        APP_TIME_ZONE_SOURCE("Claude 读取了所选时区", "应用时钟"),
        WEB_TIME_ZONE_SETTING("调整内嵌网页时区", "本机设置"),
        WEB_TIME_ZONE_APPLIED("内嵌网页时区已发送给 WebView", "渲染器更新"),
        WEB_TIME_ZONE_UNAVAILABLE("内嵌网页时区未能应用", "渲染器更新"),
        WIDGET_ENVIRONMENT_SETTING("调整小组件环境偏好", "本机设置"),
        WIDGET_ENVIRONMENT_APPLIED("已替换小组件的环境偏好", "小组件参数"),
        WIDGET_ENVIRONMENT_UNAVAILABLE("小组件的环境偏好未能替换", "小组件参数"),
        STARTUP_LANGUAGE_SETTING("调整启动请求的语言偏好", "本机设置"),
        STARTUP_LANGUAGE_APPLIED("已简化启动请求的语言头", "协议编码"),
        STARTUP_LANGUAGE_UNAVAILABLE("启动请求的语言头未能简化", "协议编码"),
        CONVERSATION_LANGUAGE_SETTING("调整会话请求的语言偏好", "本机设置"),
        CONVERSATION_LANGUAGE_APPLIED("已简化会话请求的语言头", "协议编码"),
        CONVERSATION_LANGUAGE_UNAVAILABLE("会话请求的语言头未能简化", "协议编码"),
        BROWSER_LANGUAGE_SETTING("调整帮助页的语言隐私", "本机设置"),
        BROWSER_EPHEMERAL_SETTING("调整帮助页的临时会话", "本机设置"),
        BROWSER_EPHEMERAL_REQUESTED("已请求临时会话打开帮助页", "打开帮助页"),
        BROWSER_EPHEMERAL_UNAVAILABLE("帮助页使用原有浏览方式", "打开帮助页"),
        BROWSER_LANGUAGE_APPLIED("已去掉自动附加的语言偏好", "打开帮助页"),
        CALENDAR_TIME_SETTING("调整本机日历时区转换", "本机设置"),
        CALENDAR_TIME_READ("日历搜索结果已按所选时区显示", "工具结果"),
        CALENDAR_TIME_INPUT("新建日历时间已按所选时区解释", "工具输入"),
        CALENDAR_TIME_WRITE("已准备所选时区的日历写入参数", "写入准备"),
        CALENDAR_TIME_AMBIGUOUS("日历时间需要明确偏移或顺序", "工具输入"),
        CHAT_TIME_ZONE_UNCONFIRMED("聊天请求未确认使用所选时区", "请求编码"),
        CHAT_TIME_ZONE_PHONE("聊天请求使用原时区", "请求编码"),
        SIFT("Sift 风控", "TLS 尝试"),
        SEGMENT("Segment 分析入口", "TLS 尝试"),
        SENTRY("Sentry 诊断入口", "TLS 尝试"),
        DD_RUM_REQUEST("Datadog 使用情况报告", "诊断上传"),
        DD_SPANS_REQUEST("Datadog 性能报告", "诊断上传"),
        DD_SDK_BATCH("Datadog 准备上传诊断报告", "诊断上传"),
        DD_SESSION("使用情况报告含会话编号", "诊断内容"),
        DD_VIEW("使用情况报告含页面编号", "诊断内容"),
        DD_ACTION("使用情况报告含操作编号", "诊断内容"),
        DD_USER("使用情况报告含用户编号", "诊断内容"),
        DD_ACCOUNT("使用情况报告含账号编号", "诊断内容"),
        DD_VIEW_EVENT("Datadog 页面浏览记录", "诊断内容"),
        DD_ACTION_EVENT("Datadog 操作记录", "诊断内容"),
        DD_RESOURCE_EVENT("Datadog 资源加载记录", "诊断内容"),
        DD_ERROR_EVENT("Datadog 错误记录", "诊断内容"),
        DD_TRACE("性能报告含追踪编号", "诊断内容"),
        DD_SPAN("性能报告含步骤编号", "诊断内容"),
        DD_PARENT("性能报告含上一步编号字段", "诊断内容"),
        DD_SCAN_INCOMPLETE("诊断报告字段检查未完成", "诊断内容"),
        SE_ENV("Claude 尝试上传诊断报告", "诊断上传"),
        SE_SESSION("诊断报告含使用会话", "诊断内容"),
        SE_ERROR("诊断报告含错误记录", "诊断内容"),
        SE_TRANSACTION("诊断报告含性能记录", "诊断内容"),
        SE_REPLAY("诊断报告含操作回放", "诊断内容"),
        SE_ATTACHMENT("诊断报告含诊断附件", "诊断内容"),
        SE_CLIENT_REPORT("诊断报告含发送统计", "诊断内容"),
        SE_OTHER("诊断报告含其他条目", "诊断内容"),
        SE_EVENT_ID("诊断报告含事件编号", "诊断内容"),
        SE_TRACE_ID("诊断报告含追踪编号", "诊断内容"),
        SE_USER_ID("诊断报告含用户标识", "诊断内容"),
        SE_EMAIL("诊断报告含邮箱字段", "诊断内容"),
        SE_OPERATION("诊断报告含操作名称", "诊断内容"),
        SE_REPLAY_ID("诊断报告含回放编号", "诊断内容"),
        SE_SESSION_ID("诊断报告含会话编号", "诊断内容"),
        SE_DISTINCT_ID("诊断报告含关联编号", "诊断内容"),
        SE_SCAN_LIMIT("诊断报告只检查了部分条目", "诊断内容"),
        SE_BATTERY_LEVEL("诊断报告含电量", "诊断内容"),
        SE_CHARGING("诊断报告含充电状态", "诊断内容"),
        SE_BATTERY_TEMPERATURE("诊断报告含电池温度", "诊断内容"),
        SE_BOOT_TIME("诊断报告含设备开机时间", "诊断内容"),
        SE_FREE_MEMORY("诊断报告含剩余内存", "诊断内容"),
        SE_FREE_STORAGE("诊断报告含剩余存储空间", "诊断内容"),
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
        SEGMENT_WEB_REQUEST("内嵌网页的使用统计", "网页请求"),
        PDF_VIEWER_PRIVACY_SETTING("调整 PDF 预览隐私", "本机设置"),
        PDF_INLINE_PRIVACY_APPLIED("PDF 内嵌预览已隐藏网页来源", "应用内 HTML"),
        PDF_VIEWER_PRIVACY_APPLIED("PDF 预览已加网页隐私策略", "应用内响应"),
        PDF_VIEWER_PRIVACY_UNAVAILABLE("PDF 预览未能加网页隐私策略", "应用内响应"),
        PDF_VIEWER_RESPONSE("打开 PDF 预览页", "应用内响应"),
        PDF_SCRIPT_RESPONSE("PDF 预览脚本由应用提供响应", "应用内响应"),
        PDF_SCRIPT_REQUEST("PDF 预览请求 jsDelivr 脚本", "网页请求"),
        SIFT_REQUEST("Sift 风控事件", "请求提交"),
        SIFT_ID("Sift · Android ID", "序列化"),
        SIFT_RADIO("Sift · SIM 或运营商", "序列化"),
        SIFT_BUILD("Sift · 型号或构建信息", "序列化"),
        SIFT_ADDRESSES("Sift · 本地接口地址", "序列化"),
        SIFT_APPS("Sift · 可见应用", "序列化"),
        SIFT_APPS_OMITTED("一条风控设备报告未写入应用列表", "序列化"),
        SIFT_BATCH_APPS_OMITTED("风控上传批次含一条未写入应用列表的设备报告", "批次序列化"),
        SIFT_HTTP_APPS_OMITTED("收到回应的风控请求含一条未写入应用列表的设备报告", "HTTP 回执"),
        SIFT_SDK_HTTP_APPS_OMITTED("收到回应的风控批次含一条未写入应用列表的报告", "SDK 回执"),
        SIFT_APPS_EMPTY_ARRAY("一条风控设备报告写入空应用列表", "序列化"),
        SIFT_BATCH_APPS_EMPTY_ARRAY("风控上传批次含一条空应用列表的报告", "批次序列化"),
        SIFT_HTTP_APPS_EMPTY_ARRAY("收到回应的风控请求含一条空应用列表的报告", "HTTP 回执"),
        SIFT_SDK_HTTP_APPS_EMPTY_ARRAY("收到回应的风控批次含一条空应用列表的报告", "SDK 回执"),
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
            switch (this) {
                case COVERAGE: return "部分保护需要检查";
                case FIRST_PARTY: return "Claude 连接自家服务";
                case FIRST_PARTY_EVENT: case FIRST_PARTY_REQUEST: case FP_BATCH: return "Claude 使用统计";
                case FP_PRODUCT: return "Claude 功能使用情况";
                case FP_METRIC: return "应用运行指标";
                case FP_EXPERIMENT: return "Claude 功能试验";
                case FP_FEATURE: return "Claude 功能评估";
                case FP_LAYOUT: return "应用窗口布局";
                case FP_ACCOUNT: return "使用统计 · 账号编号";
                case FP_ORGANIZATION: return "使用统计 · 组织编号";
                case FP_ANONYMOUS: return "使用统计 · 匿名编号";
                case FP_SESSION: return "使用统计 · 使用会话编号";
                case FP_CONVERSATION: return "使用统计 · 聊天编号";
                case FP_DEVICE: return "使用统计 · 手机编号";
                case FP_MODEL: return "使用统计 · 手机型号";
                case FP_PROPERTIES: return "使用统计 · 其他使用信息";
                case FP_EXPERIMENT_UNIT: return "使用统计 · 试验分组编号";
                case FP_SCAN_LIMIT: return "使用统计只检查了部分记录";
                case FP_EVENT_UNKNOWN: return "发现未归类的使用统计";
                case FIREBASE_INSTALL: return "Google 应用安装登记";
                case FIREBASE_PUSH: return "Google 通知注册";
                case FCM_TOKEN: return "获取 Google 通知凭据";
                case FCM_TOKEN_CACHE_PATH: return "沿用已有 Google 通知凭据";
                case FCM_TOKEN_REFRESH_PATH: return "尝试更新 Google 通知凭据";
                case FCM_TOKEN_FAILED: return "获取 Google 通知凭据失败";
                case FCM_NEW_TOKEN_CALLBACK: return "Claude 收到新的通知凭据";
                case PUSH_BINDING_BUILD: case PUSH_BINDING_SERIALIZED: case PUSH_BINDING_REQUEST:
                case PUSH_BINDING_PROTOCOL: return "关联此手机的 Claude 通知";
                case PUSH_BINDING_HTTP_2XX: return "Claude 通知服务已回应";
                case PUSH_BINDING_HTTP_OTHER: return "Claude 通知服务返回提示";
                case SIFT_HTTP_2XX: case SIFT_SDK_HTTP_2XX: return "风控服务已回应";
                case SIFT_HTTP_OTHER: case SIFT_SDK_HTTP_OTHER: return "风控服务返回提示";
                case SIFT_HTTP_ADDRESSES: case SIFT_SDK_HTTP_ADDRESSES: return "风控报告 · 本地网络地址";
                case SIFT_HTTP_BUILD: case SIFT_SDK_HTTP_BUILD: return "风控报告 · 手机型号和系统版本";
                case SIFT_HTTP_ID: case SIFT_SDK_HTTP_ID: return "风控报告 · Android 设备编号";
                case SIFT_HTTP_RADIO: case SIFT_SDK_HTTP_RADIO: return "风控报告 · SIM 或运营商";
                case SIFT_HTTP_APPS: case SIFT_SDK_HTTP_APPS: return "风控报告 · 应用列表";
                default: return label;
            }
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
        if (kind == Kind.USER_TIME_ZONE_SETTING && result != Outcome.FAILED) return Status.INFO;
        if (kind == Kind.USER_TIME_ZONE_APPLIED || kind == Kind.USER_TIME_ZONE_PHONE) return Status.INFO;
        if (kind == Kind.CHAT_TIME_ZONE_APPLIED || kind == Kind.CHAT_TIME_ZONE_PHONE) return Status.INFO;
        if (kind == Kind.APP_TIME_ZONE_SOURCE || kind == Kind.WEB_TIME_ZONE_SETTING
                || kind == Kind.WEB_TIME_ZONE_APPLIED || kind == Kind.WIDGET_ENVIRONMENT_SETTING
                || kind == Kind.WIDGET_ENVIRONMENT_APPLIED || kind == Kind.STARTUP_LANGUAGE_SETTING
                || kind == Kind.STARTUP_LANGUAGE_APPLIED || kind == Kind.CONVERSATION_LANGUAGE_SETTING
                || kind == Kind.CONVERSATION_LANGUAGE_APPLIED
                || kind == Kind.BROWSER_LANGUAGE_SETTING || kind == Kind.BROWSER_LANGUAGE_APPLIED
                || kind == Kind.BROWSER_EPHEMERAL_SETTING || kind == Kind.BROWSER_EPHEMERAL_REQUESTED) return Status.INFO;
        if (kind == Kind.CALENDAR_TIME_READ || kind == Kind.CALENDAR_TIME_INPUT
                || kind == Kind.CALENDAR_TIME_WRITE || kind == Kind.CALENDAR_TIME_SETTING) return Status.INFO;
        if (result == Outcome.OBSERVED
                && (kind == Kind.PDF_VIEWER_RESPONSE || kind == Kind.PDF_VIEWER_PRIVACY_APPLIED
                    || kind == Kind.PDF_VIEWER_PRIVACY_SETTING || kind == Kind.PDF_INLINE_PRIVACY_APPLIED || kind.name().endsWith("_APPS_OMITTED")
                    || kind.name().endsWith("_APPS_EMPTY_ARRAY"))) return Status.INFO;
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
        if (isDatadogEvidence(kind)) {
            if (kind == Kind.DD_SCAN_INCOMPLETE) return "诊断报告的格式或大小超出字段检查范围。网络规则独立执行。";
            if (result == Outcome.BLOCKED) return "同一个 Datadog 请求在本机被拒绝。日志没有保存报告正文或编号。";
            return "在准备上传的 Datadog 请求中发现了这类记录。发送结果尚未确认。";
        }
        if (isSentryEvidence(kind)) {
            if (result == Outcome.BLOCKED) return "隐私模块在连接 Sentry 之前拦下了这份诊断报告。";
            return "在准备上传的诊断报告中观察到此类别。日志没有保存报告内容或字段值。";
        }
        if (isFirstPartyEvidence(kind)) {
            if (kind == Kind.FP_CONVERSATION) {
                return result == Outcome.BLOCKED ? "含聊天编号的使用统计已在本机拦截。"
                        : "在 Claude 准备发送的使用统计中发现聊天编号，发送结果尚未确认。";
            }
            if (result == Outcome.BLOCKED) return "包含这类信息的 Claude 使用统计已在本机拦截。";
            return "在 Claude 准备发送的使用统计中发现了这类信息，发送结果尚未确认。";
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
        if (kind == Kind.USER_TIME_ZONE_APPLIED) return "工具结果已按所选时区转换，保留同一时刻。日志没有保存时区或时间值。";
        if (kind == Kind.USER_TIME_ZONE_PHONE) return "工具结果沿用 Claude 原来的时区。";
        if (kind == Kind.CHAT_TIME_ZONE_APPLIED) return "聊天请求已编码所选时区。此记录不代表服务端只采用这一个时间来源。";
        if (kind == Kind.APP_TIME_ZONE_SOURCE) return "应用内时钟读取已返回所选时区或当前偏移，系统时区未改变。";
        if (kind == Kind.WEB_TIME_ZONE_APPLIED) return "模块已调用 WebView 的时区更新入口。";
        if (kind == Kind.WIDGET_ENVIRONMENT_APPLIED) return "小组件参数已使用统一语言、字号和单位。";
        if (kind == Kind.STARTUP_LANGUAGE_APPLIED) return "交给编码器的启动请求语言头只保留首选语言及明确的文字体系。";
        if (kind == Kind.CONVERSATION_LANGUAGE_APPLIED) return "交给编码器的会话请求语言头只保留首选语言及明确的文字体系。";
        if (kind == Kind.BROWSER_EPHEMERAL_REQUESTED) return "已请求由支持的浏览器在临时会话打开帮助页。";
        if (kind == Kind.BROWSER_EPHEMERAL_UNAVAILABLE) return "这次交接沿用应用原有的浏览方式。";
        if (kind == Kind.BROWSER_LANGUAGE_APPLIED) return "Claude 打开帮助页时已去掉自动附加的语言。浏览器可继续使用自己的设置。";
        if (kind == Kind.CALENDAR_TIME_READ) return "已转换定时事件的显示，事件原时刻保持。";
        if (kind == Kind.CALENDAR_TIME_INPUT) return "新建单次事件的当地时间已换算成带偏移的时刻。";
        if (kind == Kind.CALENDAR_TIME_WRITE) return "模块已调整写入前的时区参数，日历是否保存仍由 Android 和 Claude 决定。";
        if (kind == Kind.CALENDAR_TIME_AMBIGUOUS) return "请输入明确的 UTC 偏移，并确认结束时间晚于开始时间。";
        if (kind == Kind.CHAT_TIME_ZONE_UNCONFIRMED) return "编码器返回时，未核对到聊天对象上的所选时区。";
        if (kind == Kind.CHAT_TIME_ZONE_PHONE) return "聊天请求沿用 Claude 原来的时区。";
        if (kind == Kind.CLIPBOARD_SUGGESTION) {
            if (result == Outcome.BLOCKED) return "已跳过用于快捷粘贴提示的剪贴板类型读取。";
            if (result == Outcome.OBSERVED) return "快捷粘贴提示调用了剪贴板检查，未记录剪贴板内容。";
        }
        if (kind == Kind.CLIPBOARD_REPORTS) {
            if (result == Outcome.BLOCKED) return "已阻止已识别的复制或粘贴统计事件交给事件记录器。";
            if (result == Outcome.OBSERVED) return "已进入复制或粘贴统计事件的构造方法，尚未验证是否发出。";
        }
        if (kind.name().startsWith("DEVICE_STATUS_")) {
            if (result == Outcome.BLOCKED) return "设备状态工具的结果编码时已去掉此类信息。";
            if (result == Outcome.OBSERVED) return "此类信息已交给工具结果编码器，尚未验证是否发出。";
        }
        if (kind.name().startsWith("DEVICE_SETTINGS_")) {
            if (result == Outcome.BLOCKED) return "应用设置工具编码时已隐藏此类信息。";
            if (result == Outcome.OBSERVED) return "此类信息已交给工具结果编码器，尚未验证是否发出。";
        }
        if (kind.name().startsWith("DEVICE_USAGE_")) {
            if (result == Outcome.BLOCKED) return "应用用量工具编码时已隐藏此类信息。";
            if (result == Outcome.OBSERVED) return "此类信息已交给工具结果编码器，尚未验证是否发出。";
        }
        if (kind == Kind.DEVICE_APP_SEARCH || kind == Kind.DEVICE_APP_USAGE) {
            if (result == Outcome.BLOCKED) return "已在设备工具读取前返回无可用数据。";
            if (result == Outcome.OBSERVED) return "设备工具进入读取方法，返回值和后续使用情况未核验。";
            if (result == Outcome.FAILED) return "这项设置未能保存。";
            return "已调整这项设备工具的读取限制。";
        }
        if (kind == Kind.SEGMENT_WEB_REQUEST) return result == Outcome.BLOCKED
                ? "模块已在本机拒绝这次网页请求。" : "网页尝试连接已知统计入口，送达情况未知。";
        if (kind == Kind.PDF_INLINE_PRIVACY_APPLIED) return "已在内嵌预览页声明不发送网页来源。外部脚本仍可能联网。";
        if (kind == Kind.PDF_VIEWER_PRIVACY_APPLIED) return "已给预览页加上隐藏来源及限制网页设备权限的响应头。脚本下载仍可能联网。";
        if (kind == Kind.PDF_VIEWER_PRIVACY_UNAVAILABLE) return "模块没有改动这次预览响应。";
        if (kind == Kind.PDF_VIEWER_RESPONSE) return "预览页由 Claude 的网页组件直接提供响应。";
        if (kind == Kind.PDF_SCRIPT_RESPONSE) return "应用为已知 PDF 脚本提供了响应，脚本来源和网络状态未验证。";
        if (kind == Kind.PDF_SCRIPT_REQUEST) return "该脚本请求交由网页组件继续处理，可能使用缓存，是否外连仍待核验。";
        if (result == Outcome.BLOCKED && (kind == Kind.SENTRY || kind == Kind.SEGMENT
                || kind == Kind.FIREBASE || kind == Kind.FIREBASE_INSTALL || kind == Kind.FIREBASE_PUSH
                || kind == Kind.FIRST_PARTY_REQUEST
                || kind == Kind.SEGMENT_REQUEST || kind == Kind.PUSH_BINDING_REQUEST))
            return "精确匹配的连接或请求被本机拒绝。";
        if ("TLS 尝试".equals(kind.layer())) return "已知主机的握手尝试；发送状态和接收端内容未核验。";
        if ("序列化".equals(kind.layer())) return "Sift 单条事件序列化时字段非空。这个阶段也用于本地去重。";
        if (kind == Kind.SIFT_BATCH_APPS_EMPTY) return "这次核对的设备条目没有非空应用列表；不能推广到其他批次。";
        if (kind.name().endsWith("_APPS_OMITTED"))
            return "核对到至少一条设备报告未写入应用列表字段。其他报告与其他应用查询仍需单独核验。";
        if (kind.name().endsWith("_APPS_EMPTY_ARRAY"))
            return "核对到至少一条设备报告写入了空数组。未记录应用名称或其他字段值。";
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

    static boolean isSentryEvidence(Kind kind) {
        return kind.name().startsWith("SE_");
    }

    static boolean isDatadogEvidence(Kind kind) {
        return kind.name().startsWith("DD_");
    }

    static String displayOutcome(Kind kind, Outcome outcome) {
        if (outcome == Outcome.OBSERVED) {
            if (kind == Kind.SIFT_HTTP_2XX || kind == Kind.SIFT_SDK_HTTP_2XX
                    || kind == Kind.PUSH_BINDING_HTTP_2XX
                    || kind.name().startsWith("SIFT_HTTP_") && kind != Kind.SIFT_HTTP_OTHER
                    || kind.name().startsWith("SIFT_SDK_HTTP_") && kind != Kind.SIFT_SDK_HTTP_OTHER)
                return "接收服务已回应";
            if (isFirstPartyEvidence(kind) || isSentryEvidence(kind) || isDatadogEvidence(kind))
                return "未确认发出";
            if (kind == Kind.COVERAGE) return "建议检查";
            return "已记录";
        }
        if (outcome == Outcome.SUCCEEDED && status(kind, outcome) == Status.HANDLED) return "副本已处理";
        return outcome.label();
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
        String searchable = (kind.name() + " " + kind.label() + " " + kind.label + " " + kind.layer() + " "
                + outcome.name() + " " + outcome.label() + " " + status(kind, outcome).label
                + " " + displayOutcome(kind, outcome) + " " + evidence(kind, outcome)).toLowerCase(Locale.ROOT);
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
