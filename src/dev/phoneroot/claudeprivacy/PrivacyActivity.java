package dev.phoneroot.claudeprivacy;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.FrameLayout;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.WindowManager;

import java.io.IOException;
import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.Locale;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.EnumMap;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import dev.phoneroot.claudeprivacy.ClaudePermissions.Permission;
import dev.phoneroot.claudeprivacy.PrivacyLog.Kind;
import dev.phoneroot.claudeprivacy.PrivacyLog.Outcome;

public final class PrivacyActivity extends Activity {
    private static final int PAPER = Color.rgb(237, 244, 241);
    private static final int PANEL = Color.WHITE;
    private static final int INK = Color.rgb(21, 47, 40);
    private static final int SECONDARY = Color.rgb(61, 87, 79);
    private static final int ACCENT = Color.rgb(17, 102, 82);
    private static final int PALE = Color.rgb(214, 239, 229);
    private static final int CHECK_MEDIA = 91;
    private static final long DAY = 86_400_000L;
    private static final String[] LOG_WINDOWS = {"今天", "近 7 天", "全部留存", "自定日期"};

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private ClaudePermissions permissions;
    private NotificationControl notifications;
    private EnumMap<Permission, ClaudePermissions.AppOpMode> permissionOps = new EnumMap<>(Permission.class);
    private PrivacyLog log;
    private LinearLayout body;
    private LinearLayout entries;
    private TextView logCount;
    private TextView retentionLabel;
    private Button alertButton;
    private TextView timeZoneLabel;
    private TextView timeZoneFeedback;
    private String status = "";
    private HookCoverage.Snapshot coverage;
    private String query = "";
    private Kind kind;
    private int window = 1;
    private int retention = 30;
    private PrivacyLog.Status riskFilter;
    private int page;
    private int permissionTier;
    private int generation;
    private int loadRevision;
    private long customStart;
    private long customEnd;
    private boolean busy;
    private boolean filtersExpanded;
    private boolean moreExpanded;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        PanelVisibility.connect(this);
        permissions = new ClaudePermissions(this);
        notifications = new NotificationControl(this);
        log = new PrivacyLog(this);
        getWindow().setStatusBarColor(PAPER);
        getWindow().setNavigationBarColor(PAPER);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        long now = System.currentTimeMillis();
        customStart = startOfDay(now - 6 * DAY);
        customEnd = startOfDay(now) + DAY - 1;
        if (state != null) {
            page = state.getInt("page");
            permissionTier = state.getInt("permission_tier");
            query = state.getString("query", "");
            window = state.getInt("window", 1);
            customStart = state.getLong("custom_start", customStart);
            customEnd = state.getLong("custom_end", customEnd);
            String savedKind = state.getString("kind");
            if (savedKind != null) kind = Kind.valueOf(savedKind);
            filtersExpanded = state.getBoolean("filters_expanded");
            moreExpanded = state.getBoolean("more_expanded");
            int savedRisk = state.getInt("risk", -1);
            if (savedRisk >= 0 && savedRisk < PrivacyLog.Status.values().length) {
                riskFilter = PrivacyLog.Status.values()[savedRisk];
            }
        }
        if (getIntent().getBooleanExtra("open_logs", false)) page = 2;
        render();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent.getBooleanExtra("open_logs", false)) {
            page = 2;
            render();
        }
    }

    @Override protected void onResume() {
        super.onResume();
        if (body != null && page == 0 && !busy) refreshPermissions(generation);
        if (body != null && page == 1) {
            body.removeAllViews();
            renderAttachments();
        }
        if (body != null && page == 2) {
            if (alertButton != null) alertButton.setText(alertLabel());
            refreshLogs();
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("page", page);
        state.putInt("permission_tier", permissionTier);
        state.putString("query", query);
        state.putInt("window", window);
        state.putInt("risk", riskFilter == null ? -1 : riskFilter.ordinal());
        if (kind != null) state.putString("kind", kind.name());
        state.putLong("custom_start", customStart);
        state.putLong("custom_end", customEnd);
        state.putBoolean("filters_expanded", filtersExpanded);
        state.putBoolean("more_expanded", moreExpanded);
        super.onSaveInstanceState(state);
    }

    private void render() {
        int run = ++generation;
        LinearLayout root = stack();
        root.setBackgroundColor(PAPER);
        LinearLayout header = stack();
        header.setPadding(dp(16), dp(10), dp(16), dp(4));
        header.addView(text("Claude 隐私", 22, INK, true));
        root.addView(header);

        LinearLayout tabs = tabRow();
        tabs.setPadding(dp(16), dp(2), dp(16), dp(10));
        String[] names = {"权限", "附件", "日志"};
        for (int i = 0; i < names.length; i++) {
            final int index = i;
            View tab = navigationTab(names[i], page == i, i, false);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1);
            p.setMargins(dp(3), 0, dp(3), 0);
            tabs.addView(tab, p);
            tab.setOnClickListener(v -> {
                if (page != index) {
                    page = index;
                    status = "";
                    render();
                }
            });
        }
        root.addView(tabs);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        body = stack();
        body.setPadding(dp(18), dp(4), dp(18), dp(20));
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        if (page == 0) {
            refreshPermissions(run);
        } else if (page == 1) {
            renderAttachments();
        } else {
            renderLogs();
        }
    }

    private void refreshPermissions(int run) {
        body.removeAllViews();
        section("Claude 权限", "开关无需重启手机。撤销运行时权限可能结束 Claude。");
        body.addView(cardText(busy ? "正在应用并回读系统状态…" : "正在读取 Android 实际状态…"));
        if (busy) return;
        worker.execute(() -> {
            ClaudePermissions.Snapshot state = permissions.read();
            EnumMap<Permission, ClaudePermissions.AppOpMode> ops = new EnumMap<>(Permission.class);
            NotificationControl.State notice = NotificationControl.State.UNKNOWN;
            try { ops.putAll(permissions.appOps(state)); } catch (IOException ignored) {}
            if (state.canChange()) {
                try { notice = notifications.read(); } catch (IOException ignored) {}
            }
            final NotificationControl.State noticeState = notice;
            HookCoverage.Snapshot hooks = HookCoverage.read(this, PrivacyLog.installedVersion(this),
                    (int) PrivacyLog.packageVersion(this, getPackageName()));
            ui.post(() -> {
                if (run == generation && !isFinishing() && !busy) {
                    permissionOps = ops;
                    coverage = hooks;
                    showPermissionRows(state, noticeState);
                }
            });
        });
    }

    private void showPermissionRows(ClaudePermissions.Snapshot state, NotificationControl.State notice) {
        body.removeAllViews();
        section("Claude 权限", "开关无需重启手机。撤销运行时权限可能结束 Claude。");
        if (!status.isEmpty()) body.addView(cardText(status));
        if (!state.installed) {
            body.addView(cardText("未找到 Claude，暂无可管理权限。"));
            return;
        }
        LinearLayout tabs = tabRow();
        String[] labels = {"日常功能", "敏感访问", "网络与账号"};
        for (int i = 0; i < labels.length; i++) {
            final int tier = i;
            View select = navigationTab(labels[i], i == permissionTier, i, true);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1);
            p.setMargins(dp(2), 0, dp(2), 0);
            tabs.addView(select, p);
            select.setOnClickListener(v -> {
                if (permissionTier != tier) {
                    permissionTier = tier;
                    showPermissionRows(state, notice);
                }
            });
        }
        body.addView(tabs);
        gap(body, 10);
        switch (permissionTier) {
            case 1: showSensitivePermissions(state); break;
            case 2: showNetworkPermissions(); break;
            default: showDailyPermissions(state, notice);
        }
    }

    private void showDailyPermissions(ClaudePermissions.Snapshot state, NotificationControl.State notice) {
        section("日常功能", "按需授权语音和日程。通知允许后可单独调整类别。");
        LinearLayout audio = card();
        addPermission(audio, state, Permission.MICROPHONE, "麦克风", "用于 Claude 语音输入。", Kind.MICROPHONE);
        if (state.declared(Permission.MICROPHONE)) {
            Button microphone = button("打开系统麦克风授权", false);
            microphone.setOnClickListener(v -> startActivity(permissions.permissionsIntent()));
            audio.addView(microphone);
            audio.addView(text("可在 Claude 的系统权限或系统弹窗选择「仅在使用时」或「仅本次」，选项随 Android 版本而异。",
                    13, SECONDARY, false));
        }
        body.addView(audio);

        LinearLayout calendar = card();
        addPermission(calendar, state, Permission.CALENDAR_WRITE, "写入日历",
                "允许访问系统的日程写入能力，包括修改或删除。创建日程需要 Claude 支持。",
                Kind.CALENDAR);
        calendar.addView(text("读取日历 · " + accessLabel(state, Permission.CALENDAR_READ), 14, SECONDARY, false));
        if (state.declared(Permission.CALENDAR_READ)) {
            Button read = button("管理日历读取", false);
            read.setOnClickListener(v -> {
                permissionTier = 1;
                showPermissionRows(state, notice);
            });
            calendar.addView(read);
        }
        body.addView(calendar);

        LinearLayout delivery = card();
        if (notice == NotificationControl.State.UNKNOWN) {
            delivery.addView(text("通知显示", 17, INK, true));
            delivery.addView(text("系统回读不可用，请前往系统设置管理。", 14, SECONDARY, false));
        } else {
            addToggle(delivery, "通知显示", notice == NotificationControl.State.ENABLED
                    ? "系统允许展示。实际展示还受通知类别和勿扰模式影响。"
                    : "系统已关闭展示。开启后可选择保留的通知类别。",
                    notice == NotificationControl.State.ENABLED,
                    value -> change(Kind.NOTIFICATION, value, () -> notifications.set(value)));
        }
        Button categories = button("按类别管理通知", false);
        categories.setOnClickListener(v -> startActivity(notifications.settingsIntent()));
        delivery.addView(categories);
        delivery.addView(text("类别、声音与锁屏显示以 Claude 在 Android 注册的通知渠道为准。推送注册在「网络与账号」。",
                13, SECONDARY, false));
        body.addView(delivery);
    }

    private void showSensitivePermissions(ClaudePermissions.Snapshot state) {
        section("能读取本机数据的权限", "需要分享位置时可先选择粗略位置。系统已有授权会如实显示。");
        LinearLayout location = card();
        location.addView(text("位置 · " + locationLabel(state.location), 17, INK, true));
        if (state.declared(Permission.COARSE_LOCATION)) {
            location.addView(text("粗略 · " + accessLabel(state, Permission.COARSE_LOCATION)
                    + "    精确 · " + accessLabel(state, Permission.FINE_LOCATION), 14, SECONDARY, false));
        }
        Button locationMode = button("调整定位", false);
        locationMode.setEnabled(state.canChange() && state.declared(Permission.COARSE_LOCATION));
        locationMode.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("Claude 定位")
                .setSingleChoiceItems(new String[]{"关闭", "仅粗略位置", "精确位置"},
                        state.location.ordinal(), (dialog, choice) -> {
                            dialog.dismiss();
                            change(Kind.LOCATION, choice != 0, () ->
                                    permissions.setLocation(ClaudePermissions.LocationMode.values()[choice]));
                        }).setNegativeButton("取消", null).show());
        location.addView(locationMode);
        if (state.declared(Permission.BACKGROUND_LOCATION)) addPermission(location, state,
                Permission.BACKGROUND_LOCATION, "后台定位", "单独控制后台访问。", Kind.LOCATION);
        body.addView(location);

        LinearLayout access = card();
        addPermission(access, state, Permission.CALENDAR_READ, "读取日历", "允许读取 Android 本地日历。", Kind.CALENDAR);
        addPermission(access, state, Permission.CAMERA, "相机", "系统相机权限。已选附件另由附件面板管理。", Kind.PERMISSION);
        body.addView(access);
        addPermissionFamily(state, "文件与媒体", "优先使用文件选择器，仅交付选中的附件。",
                new Permission[]{Permission.STORAGE, Permission.PHOTOS, Permission.VIDEOS, Permission.MEDIA_AUDIO},
                new String[]{"读取共享存储", "读取照片", "读取视频", "读取音频"});
        addPermissionFamily(state, "联系人与通信", "分别控制读取、写入和发送。建议按具体功能授权。",
                new Permission[]{Permission.CONTACTS_READ, Permission.CONTACTS_WRITE, Permission.PHONE_STATE,
                        Permission.PHONE_NUMBER, Permission.SMS_READ, Permission.SMS_SEND},
                new String[]{"读取联系人", "写入联系人", "电话状态", "电话号码", "读取短信", "发送短信"});
        addPermissionFamily(state, "传感器与附近设备", "可独立管理前后台传感器、活动识别及蓝牙能力。",
                new Permission[]{Permission.BODY_SENSORS, Permission.BACKGROUND_SENSORS,
                        Permission.ACTIVITY_RECOGNITION, Permission.BLUETOOTH_SCAN, Permission.BLUETOOTH_CONNECT,
                        Permission.BLUETOOTH_ADVERTISE, Permission.NEARBY_WIFI},
                new String[]{"身体传感器", "后台传感器", "识别活动", "扫描蓝牙", "蓝牙连接", "蓝牙广播", "附近 Wi-Fi"});
        if (PrivacyLog.installedVersion(this) == VerifiedNetwork.VERSION) {
            section("剪贴板", "两个开关分别控制自动提示和内嵌网页统计。");
            LinearLayout clipboard = card();
            addToggle(clipboard, "限制自动检查剪贴板",
                    "可能不再显示 Claude 的快捷粘贴提示。可继续在输入框内主动粘贴。",
                    GuardSettings.get(this, GuardSettings.CLIPBOARD_SUGGESTION),
                    value -> changeSetting(GuardSettings.CLIPBOARD_SUGGESTION, Kind.CLIPBOARD_SUGGESTION, value));
            addToggle(clipboard, "限制内嵌网页复制与粘贴统计",
                    "阻止已识别的两类统计事件，复制和粘贴操作仍可使用。",
                    GuardSettings.get(this, GuardSettings.CLIPBOARD_REPORTS),
                    value -> changeSetting(GuardSettings.CLIPBOARD_REPORTS, Kind.CLIPBOARD_REPORTS, value));
            body.addView(clipboard);
            section("Claude 的设备工具", "默认限制下列信息。需要某一项时可单独放开，无需重启手机。");
            LinearLayout device = card();
            addToggle(device, "限制搜索本机应用", "设备工具可能无法按名字找到本机应用。",
                    GuardSettings.get(this, GuardSettings.DEVICE_APP_SEARCH),
                    value -> changeSetting(GuardSettings.DEVICE_APP_SEARCH, Kind.DEVICE_APP_SEARCH, value));
            addToggle(device, "限制读取应用使用时间", "设备工具可能无法回答某个应用用了多久。",
                    GuardSettings.get(this, GuardSettings.DEVICE_APP_USAGE),
                    value -> changeSetting(GuardSettings.DEVICE_APP_USAGE, Kind.DEVICE_APP_USAGE, value));
            for (DeviceToolResults.Group group : DeviceToolResults.Group.values()) {
                if (!group.key.startsWith("device_status_")) continue;
                addToggle(device, "隐藏" + group.label, "从设备状态工具的结果中移除此类信息。",
                        GuardSettings.get(this, group.key), value -> changeSetting(group.key, group.event, value));
            }
            body.addView(device);
            section("Claude 的应用设置工具", "默认隐藏下列详情。需要提供某项时，可单独放开。");
            LinearLayout appSettings = card();
            for (DeviceToolResults.Group group : DeviceToolResults.Group.values()) {
                if (!group.key.startsWith("device_settings_")) continue;
                addToggle(appSettings, "隐藏" + group.label, "从应用设置工具的结果中隐藏此类信息。",
                        GuardSettings.get(this, group.key), value -> changeSetting(group.key, group.event, value));
            }
            body.addView(appSettings);
            section("Claude 的应用用量工具", "可分别隐藏汇总和逐应用详情。隐藏应用名单时，逐应用明细也会隐藏。");
            LinearLayout appUsage = card();
            for (DeviceToolResults.Group group : DeviceToolResults.Group.values()) {
                if (!group.key.startsWith("device_usage_")) continue;
                addToggle(appUsage, "隐藏" + group.label, "从应用用量工具的结果中隐藏此类信息。",
                        GuardSettings.get(this, group.key), value -> changeSetting(group.key, group.event, value));
            }
            body.addView(appUsage);
            addTimeZoneControl();
        }
        LinearLayout systemControls = card();
        systemControls.addView(text("单个附件由文件选择器授权。健康数据请在 Health Connect 里管理，账号连接器请在 Claude 里管理。",
                14, SECONDARY, false));
        Button system = button("Claude 其他系统权限", false);
        system.setOnClickListener(v -> startActivity(permissions.permissionsIntent()));
        systemControls.addView(system);
        body.addView(systemControls);
    }

    private void addTimeZoneControl() {
        LinearLayout card = card();
        timeZoneLabel = text("Claude 时区 · " + timeZoneName(GuardSettings.timeZone(this)), 17, INK, true);
        card.addView(timeZoneLabel);
        card.addView(text("用于普通聊天和 Claude 的「用户时间」工具。可手动选与出口地区对应的时区。",
                14, SECONDARY, false));
        Button change = button("设置 Claude 时区", false);
        change.setOnClickListener(v -> showTimeZoneChoices());
        card.addView(change);
        addToggle(card, "转换本机日历时间",
                "用所选时区显示定时搜索结果，并解释新建单次事件中未指定偏移的时间。",
                GuardSettings.get(this, GuardSettings.CALENDAR_TIME_ZONE),
                value -> changeSetting(GuardSettings.CALENDAR_TIME_ZONE, Kind.CALENDAR_TIME_SETTING, value));
        addToggle(card, "内嵌网页使用所选时区",
                "仅在已验证的 WebView 版本生效。开启、关闭或更换时区后，请重开 Claude。",
                GuardSettings.get(this, GuardSettings.WEB_TIME_ZONE),
                value -> changeSetting(GuardSettings.WEB_TIME_ZONE, Kind.WEB_TIME_ZONE_SETTING, value));
        addToggle(card, "小组件使用统一偏好",
                "给小组件脚本提供美式英语、标准字号、美制、华氏和 12 小时制。布局尺寸和时区照常提供。",
                GuardSettings.get(this, GuardSettings.WIDGET_ENVIRONMENT),
                value -> changeSetting(GuardSettings.WIDGET_ENVIRONMENT, Kind.WIDGET_ENVIRONMENT_SETTING, value));
        timeZoneFeedback = text("", 14, SECONDARY, false);
        timeZoneFeedback.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        timeZoneFeedback.setVisibility(View.GONE);
        card.addView(timeZoneFeedback);
        body.addView(card);
    }

    private String timeZoneName(String zone) {
        if (zone.isEmpty()) return "跟随手机";
        if (UserTimeZone.EASTERN.equals(zone)) return "美国东部（纽约）";
        if (UserTimeZone.PACIFIC.equals(zone)) return "美国西部（洛杉矶）";
        if ("UTC".equals(zone)) return "协调世界时（UTC）";
        return zone;
    }

    private void showTimeZoneChoices() {
        String[] zones = {"", UserTimeZone.EASTERN, UserTimeZone.PACIFIC, "UTC"};
        String saved = GuardSettings.timeZone(this);
        int selected = java.util.Arrays.asList(zones).indexOf(saved);
        new AlertDialog.Builder(this).setTitle("Claude 时区")
                .setSingleChoiceItems(new String[]{"跟随手机", "美国东部（纽约）", "美国西部（洛杉矶）",
                        "协调世界时（UTC）", selected < 0 ? "自定义 · " + saved : "搜索其他时区"},
                        selected < 0 ? zones.length : selected,
                        (dialog, index) -> {
                            dialog.dismiss();
                            if (index < zones.length) saveTimeZone(zones[index]);
                            else showCustomTimeZone();
                        })
                .setNegativeButton("取消", null).show();
    }

    private void showCustomTimeZone() {
        LinearLayout container = stack();
        container.setPadding(dp(20), dp(5), dp(20), dp(5));
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setMinHeight(dp(48));
        input.setHint("城市名或时区，例如 Tokyo");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        container.addView(input);
        ListView matches = new ListView(this);
        ArrayAdapter<String> zones = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1,
                new ArrayList<>(UserTimeZone.choices("")));
        matches.setAdapter(zones);
        container.addView(matches, new LinearLayout.LayoutParams(-1, dp(180)));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("搜索其他时区")
                .setView(container).setNegativeButton("取消", null).setPositiveButton("保存", null).create();
        matches.setOnItemClickListener((parent, row, position, id) -> {
            String zone = zones.getItem(position);
            if (zone == null) return;
            dialog.dismiss();
            saveTimeZone(zone);
        });
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) {
                zones.clear();
                zones.addAll(UserTimeZone.choices(value.toString()));
            }
            @Override public void afterTextChanged(Editable value) {}
        });
        dialog.show();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String normalized = UserTimeZone.normalize(input.getText().toString());
            if (normalized == null || normalized.isEmpty()) {
                input.setError("请选择列表中的时区，或输入完整名称");
                return;
            }
            dialog.dismiss();
            saveTimeZone(normalized);
        });
    }

    private void saveTimeZone(String id) {
        worker.execute(() -> {
            boolean stored = GuardSettings.setTimeZone(this, id);
            log.add(Kind.USER_TIME_ZONE_SETTING, stored ? Outcome.CHANGED : Outcome.FAILED);
            ui.post(() -> {
                if (isFinishing() || timeZoneLabel == null || !timeZoneLabel.isAttachedToWindow()) return;
                if (stored) timeZoneLabel.setText("Claude 时区 · " + timeZoneName(id));
                timeZoneFeedback.setTextColor(stored ? SECONDARY : 0xff8e371c);
                timeZoneFeedback.setText(stored ? "已保存" : "未能保存，请重试");
                timeZoneFeedback.setVisibility(View.VISIBLE);
            });
        });
    }

    private void addPermissionFamily(ClaudePermissions.Snapshot state, String title, String detail,
                                     Permission[] items, String[] names) {
        LinearLayout group = card();
        group.addView(text(title, 17, INK, true));
        group.addView(text(detail, 14, SECONDARY, false));
        boolean visible = false;
        for (int i = 0; i < items.length; i++) {
            if (!state.declared(items[i])) continue;
            addPermission(group, state, items[i], names[i], "", Kind.PERMISSION);
            visible = true;
        }
        if (visible) body.addView(group);
    }

    private void showNetworkPermissions() {
        LinearLayout verification = card();
        verification.addView(text("防护覆盖", 17, INK, true));
        if (coverage == null) {
            verification.addView(text("当前版本暂无启动报告。检查 Vector 作用域后重开 Claude。",
                    14, SECONDARY, false));
        } else {
            DateFormat time = new SimpleDateFormat("yyyy/MM/dd HH:mm:ss XXX", Locale.getDefault());
            verification.addView(text("最近一次启动报告 " + time.format(new Date(coverage.timestamp)),
                    14, SECONDARY, false));
            Button details = button("查看观察点状态", false);
            details.setOnClickListener(v -> showCoverage(coverage));
            verification.addView(details);
        }
        body.addView(verification);
        section("可分离的网络连接", "默认允许推送注册。诊断和分析规则仅匹配已列出的入口。");
        LinearLayout diag = card();
        addToggle(diag, "Datadog 诊断阻断", "单独控制进程内防护。FlClash 同名规则仍由 FlClash 管理。",
                GuardSettings.get(this, GuardSettings.DATADOG),
                value -> changeSetting(GuardSettings.DATADOG, Kind.DIAGNOSTIC, value));
        addToggle(diag, "Sentry 诊断阻断", "仅规则列出的接收主机。", GuardSettings.get(this, GuardSettings.SENTRY),
                value -> changeSetting(GuardSettings.SENTRY, Kind.SENTRY, value));
        addToggle(diag, "Segment 分析阻断", "仅已识别的分析收集入口。", GuardSettings.get(this, GuardSettings.SEGMENT),
                value -> changeSetting(GuardSettings.SEGMENT, Kind.SEGMENT, value));
        addToggle(diag, "第一方事件阻断", "仅当前核验版本的行为事件 POST 路由。", GuardSettings.get(this, GuardSettings.FIRST_PARTY),
                value -> changeSetting(GuardSettings.FIRST_PARTY, Kind.FIRST_PARTY_REQUEST, value));
        addToggle(diag, "减少启动请求的语言偏好",
                "启动时只发送首选语言和明确指定的文字体系，省去地区和候选语言。",
                GuardSettings.get(this, GuardSettings.STARTUP_LANGUAGE),
                value -> changeSetting(GuardSettings.STARTUP_LANGUAGE, Kind.STARTUP_LANGUAGE_SETTING, value));
        addToggle(diag, "减少会话请求的语言偏好",
                "只简化已核验会话请求的语言头。会话正文使用的显示语言不变。",
                GuardSettings.get(this, GuardSettings.CONVERSATION_LANGUAGE),
                value -> changeSetting(GuardSettings.CONVERSATION_LANGUAGE, Kind.CONVERSATION_LANGUAGE_SETTING, value));
        addToggle(diag, "打开帮助页时少传语言偏好",
                "去掉 Claude 自动附给浏览器的语言偏好。浏览器仍可使用自己的语言设置。",
                GuardSettings.get(this, GuardSettings.BROWSER_LANGUAGE),
                value -> changeSetting(GuardSettings.BROWSER_LANGUAGE, Kind.BROWSER_LANGUAGE_SETTING, value));
        addToggle(diag, "帮助页使用临时浏览会话",
                "支持的浏览器可隔离帮助页的 Cookie。浏览器仍会使用自己的语言、时区和设备设置。",
                GuardSettings.get(this, GuardSettings.BROWSER_EPHEMERAL),
                value -> changeSetting(GuardSettings.BROWSER_EPHEMERAL, Kind.BROWSER_EPHEMERAL_SETTING, value));
        addToggle(diag, "保护 PDF 预览的网页隐私", "隐藏已识别的预览页来源，通过本地网页响应加载时还限制定位、相机、麦克风和动作传感器。外部脚本仍可能联网。",
                GuardSettings.get(this, GuardSettings.PDF_VIEWER_PRIVACY),
                value -> changeSetting(GuardSettings.PDF_VIEWER_PRIVACY, Kind.PDF_VIEWER_PRIVACY_SETTING, value));
        addToggle(diag, "Firebase 安装服务阻断", "仅控制 Claude 主进程访问安装服务，可能影响依赖安装实例的功能。",
                GuardSettings.get(this, GuardSettings.FIREBASE_INSTALL),
                value -> changeSetting(GuardSettings.FIREBASE_INSTALL, Kind.FIREBASE_INSTALL, value));
        addToggle(diag, "Firebase 推送注册阻断", "仅控制 Claude 主进程访问注册服务。现有绑定和系统推送仍由系统管理。",
                GuardSettings.get(this, GuardSettings.FIREBASE_PUSH),
                value -> changeSetting(GuardSettings.FIREBASE_PUSH, Kind.FIREBASE_PUSH, value));
        addToggle(diag, "Claude 推送频道绑定阻断", "拒绝已核验版本的组织频道注册。可能影响推送，已有绑定仍可能有效。",
                GuardSettings.get(this, GuardSettings.PUSH_BINDING),
                value -> changeSetting(GuardSettings.PUSH_BINDING, Kind.PUSH_BINDING_REQUEST, value));
        body.addView(diag);
        body.addView(cardText("账号、共享和连接器在 Claude 内管理。使用同一云端账号仍可关联已提交内容。"));
    }

    private void showCoverage(HookCoverage.Snapshot snapshot) {
        ScrollView scroll = new ScrollView(this);
        LinearLayout content = stack();
        content.setPadding(dp(20), dp(8), dp(20), dp(20));
        scroll.addView(content);
        content.addView(text("Claude " + snapshot.claudeVersion
                + " · 钩子安装状态。实际命中、拒绝或回执请查日志。", 14, SECONDARY, false));
        for (boolean versionSpecific : new boolean[]{false, true}) {
            gap(content, 12);
            content.addView(text(versionSpecific ? "依赖 Claude 版本" : "Android 与通用入口",
                    16, INK, true));
            for (HookCoverage.Point point : HookCoverage.Point.values()) {
                if (point.versionSpecific != versionSpecific) continue;
                HookCoverage.State state = snapshot.state(point);
                int color = state == HookCoverage.State.INSTALLED ? ACCENT : INK;
                TextView row = text(point.label + " · " + state.label, 14, color, false);
                row.setPadding(0, dp(5), 0, dp(5));
                content.addView(row);
            }
        }
        new AlertDialog.Builder(this).setTitle("观察点状态").setView(scroll)
                .setPositiveButton("完成", null).show();
    }

    private static String locationLabel(ClaudePermissions.LocationMode mode) {
        switch (mode) {
            case APPROXIMATE: return "仅粗略位置";
            case PRECISE: return "精确位置";
            default: return "关闭";
        }
    }

    private void addPermission(LinearLayout parent, ClaudePermissions.Snapshot state,
                               Permission permission, String name, String note, Kind kind) {
        if (!state.declared(permission)) {
            parent.addView(text(name, 17, INK, true));
            parent.addView(text("当前实装未声明可切换的权限。", 14, SECONDARY, false));
            gap(parent, 10);
            return;
        }
        String detail = accessLabel(state, permission) + (note.isEmpty() ? "" : "\n" + note);
        Switch toggle = addToggle(parent, name, detail, state.granted(permission),
                value -> change(kind, value, () -> permissions.set(permission, value)));
        toggle.setEnabled(state.canChange());
    }

    private String accessLabel(ClaudePermissions.Snapshot state, Permission permission) {
        if (!state.declared(permission)) return "当前版本未声明";
        switch (ClaudePermissions.access(state.granted(permission), permissionOps.get(permission))) {
            case CLOSED: return "未授权";
            case SYSTEM_RESTRICTED: return "已授权 · 系统限制访问";
            case FOREGROUND: return "仅在使用时允许";
            case GRANTED: return "已授权 · 系统允许访问";
            default: return "已授权 · 由系统管理";
        }
    }

    private void change(Kind kind, boolean enabled, Action action) {
        if (busy) return;
        busy = true;
        refreshPermissions(generation);
        worker.execute(() -> {
            String result;
            try {
                action.run();
                log.add(kind, enabled ? Outcome.ENABLED : Outcome.DISABLED);
                result = "Android 已回读并确认更新。";
            } catch (IOException | RuntimeException unavailable) {
                log.add(kind, Outcome.FAILED);
                result = "系统未确认更改。可查看 Claude 的系统权限设置。";
            }
            final String answer = result;
            ui.post(() -> {
                busy = false;
                status = answer;
                if (page == 0 && !isFinishing()) refreshPermissions(generation);
            });
        });
    }

    private void changeSetting(String key, Kind kind, boolean value) {
        worker.execute(() -> {
            boolean stored = GuardSettings.set(this, key, value);
            log.add(kind, stored ? (value ? Outcome.ENABLED : Outcome.DISABLED) : Outcome.FAILED);
            ui.post(() -> {
                if (!stored && !isFinishing()) {
                    status = "未能保存，请重试。";
                    render();
                }
            });
        });
    }

    private void renderAttachments() {
        section("上传前净化", "通过 Claude 的文件入口选择。净化成功才交付副本，原件保留。");
        LinearLayout toggles = card();
        addToggle(toggles, "照片附件", "允许重新编码后的静态照片。去除 GPS、拍摄时间和时区等文件元数据。",
                GuardSettings.get(this, GuardSettings.PHOTO),
                value -> changeSetting(GuardSettings.PHOTO, Kind.PHOTO, value));
        addToggle(toggles, "视频附件", "允许重新编码后的支持格式。遇到不支持的编码或处理失败会取消交付。",
                GuardSettings.get(this, GuardSettings.VIDEO),
                value -> changeSetting(GuardSettings.VIDEO, Kind.VIDEO, value));
        addToggle(toggles, "移除视频音轨", "用于隐藏语音和环境声音。开启后需重新处理旧的带声暂存视频，画面仍会上传。",
                GuardSettings.get(this, GuardSettings.VIDEO_MUTE),
                value -> changeSetting(GuardSettings.VIDEO_MUTE, Kind.VIDEO_MUTED, value));
        addToggle(toggles, "文档附件", "PDF 重建为页面图像，DOCX 仅提取正文为文本。可见内容及纯文本中的敏感信息仍保留。",
                GuardSettings.get(this, GuardSettings.DOCUMENT),
                value -> changeSetting(GuardSettings.DOCUMENT, Kind.MEDIA_ACCESS, value));
        body.addView(toggles);
        LinearLayout prepared = card();
        prepared.addView(text("待添加的附件", 18, INK, true));
        ArrayList<android.net.Uri> batch = PreparedAttachments.read(this);
        if (batch.isEmpty()) {
            prepared.addView(text("从文件管理器或相册分享给「Claude 隐私」，处理后回到 Claude，在「文件」中添加副本。", 14, SECONDARY, false));
        } else {
            prepared.addView(text("已准备 " + batch.size() + " 个。回到 Claude，在「文件」中添加。", 14, SECONDARY, false));
            Button discard = button("清除暂存附件", false);
            discard.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("清除暂存附件？")
                    .setMessage("这会删除本机暂存副本，原文件保留。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("清除", (dialog, which) -> {
                        PreparedAttachments.discard(this, batch);
                        body.removeAllViews();
                        renderAttachments();
                    }).show());
            prepared.addView(discard);
        }
        body.addView(prepared);
        List<java.io.File> sent = PreparedAttachments.delivered(this);
        LinearLayout delivered = card();
        delivered.addView(text("已交付的本机副本", 18, INK, true));
        delivered.addView(text(sent.isEmpty() ? "没有可清除的已交付副本。"
                : AttachmentFiles.countCopies(sent) + " 个文件，" + sent.size() + " 批。",
                14, SECONDARY, false));
        if (!sent.isEmpty()) {
            Button erase = button("清除已交付副本", false);
            erase.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("清除已交付副本？")
                    .setMessage("清理这些批次的本机副本。已打开或已上传的文件由 Claude 独立处理。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("清除", (dialog, which) -> {
                        int failed = PreparedAttachments.clearDelivered(this, sent);
                        status = failed == 0 ? "已清除确认的本机副本。" : failed + " 批清理失败，可重试。";
                        body.removeAllViews();
                        renderAttachments();
                    }).show());
            delivered.addView(erase);
        }
        body.addView(delivered);
        LinearLayout help = card();
        help.addView(text("先在本机试一次", 18, INK, true));
        help.addView(text("可以选择一份文件检查净化结果。此入口不会把文件发送给 Claude。", 14, SECONDARY, false));
        Button inspect = button("选择测试文件", true);
        inspect.setOnClickListener(v -> startActivityForResult(
                new Intent(this, PrivatePickerActivity.class).setType("*/*")
                        .putExtra(GuardSettings.CHECK_ONLY, true), CHECK_MEDIA));
        help.addView(inspect);
        if (!status.isEmpty()) help.addView(text(status, 14, ACCENT, true));
        body.addView(help);
        body.addView(cardText("画面内可见地点、时间水印和语音内容会保留。需要相机拍摄时，可先拍好再导入。"));
    }

    @Override protected void onActivityResult(int requestCode, int result, Intent data) {
        super.onActivityResult(requestCode, result, data);
        if (requestCode == CHECK_MEDIA && result == RESULT_OK && data != null && data.getData() != null) {
            status = "本机副本已生成，未发送给 Claude。";
            if (page == 1) render();
        }
    }

    private void renderLogs() {
        LinearLayout tools = card();
        EditText search = new EditText(this);
        search.setSingleLine(true);
        search.setInputType(InputType.TYPE_CLASS_TEXT);
        search.setHint("搜索日志，如「聊天编号」");
        search.setContentDescription("搜索日志");
        search.setText(query);
        search.setTextSize(15);
        search.setMinHeight(dp(48));
        tools.addView(search);
        LinearLayout menu = new LinearLayout(this);
        Button filterButton = button(filterLabel(), false);
        Button moreButton = button(moreExpanded ? "收起工具" : "更多", false);
        menu.addView(filterButton, new LinearLayout.LayoutParams(0, -2, 1));
        menu.addView(moreButton, new LinearLayout.LayoutParams(0, -2, 1));
        tools.addView(menu);
        LinearLayout criteria = stack();
        criteria.setVisibility(filtersExpanded ? View.VISIBLE : View.GONE);
        tools.addView(criteria);
        LinearLayout extra = stack();
        extra.setVisibility(moreExpanded ? View.VISIBLE : View.GONE);
        tools.addView(extra);
        filterButton.setOnClickListener(v -> {
            filtersExpanded = !filtersExpanded;
            criteria.setVisibility(filtersExpanded ? View.VISIBLE : View.GONE);
            filterButton.setText(filterLabel());
        });
        moreButton.setOnClickListener(v -> {
            moreExpanded = !moreExpanded;
            extra.setVisibility(moreExpanded ? View.VISIBLE : View.GONE);
            moreButton.setText(moreExpanded ? "收起工具" : "更多");
        });
        Button event = button(kind == null ? "全部事件类型" : kind.label(), false);
        event.setOnClickListener(v -> chooseLogKind(() -> {
            event.setText(kind == null ? "全部事件类型" : kind.label());
            filterButton.setText(filterLabel());
            refreshLogs();
        }));
        criteria.addView(event);
        ArrayList<String> statuses = new ArrayList<>();
        statuses.add("全部状态");
        for (PrivacyLog.Status status : PrivacyLog.Status.values()) statuses.add(status.label);
        Spinner risks = spinner(statuses);
        risks.setContentDescription("隐私风险状态");
        risks.setSelection(riskFilter == null ? 0 : 1 + riskFilter.ordinal());
        criteria.addView(risks);
        Button alerts = button(alertLabel(), false);
        alertButton = alerts;
        alerts.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("风险提醒")
                .setSingleChoiceItems(PrivacyAlerts.LEVELS, PrivacyAlerts.level(this), (dialog, choice) -> {
                    PrivacyAlerts.setLevel(this, choice);
                    alerts.setText(alertLabel());
                    dialog.dismiss();
                }).setNeutralButton("发送测试通知", (dialog, choice) -> {
                    if (!PrivacyAlerts.post(this, "测试提醒")) {
                        startActivity(new Intent("android.settings.APP_NOTIFICATION_SETTINGS")
                                .putExtra("android.provider.extra.APP_PACKAGE", getPackageName()));
                    }
                }).setNegativeButton("关闭", null).show());
        extra.addView(alerts);
        Spinner range = spinner(java.util.Arrays.asList(LOG_WINDOWS));
        range.setContentDescription("日志日期范围");
        range.setSelection(window);
        criteria.addView(range);
        LinearLayout dates = new LinearLayout(this);
        criteria.addView(dates);
        Button from = button("开始日期", false);
        Button to = button("结束日期", false);
        dates.addView(from, new LinearLayout.LayoutParams(0, -2, 1));
        dates.addView(to, new LinearLayout.LayoutParams(0, -2, 1));
        setDateLabels(from, to);
        dates.setVisibility(window == 3 ? View.VISIBLE : View.GONE);
        from.setOnClickListener(v -> dateDialog(true, from, to));
        to.setOnClickListener(v -> dateDialog(false, from, to));
        Button reset = button("重置筛选", false);
        reset.setOnClickListener(v -> {
            kind = null;
            event.setText("全部事件类型");
            risks.setSelection(0);
            range.setSelection(1);
            filterButton.setText(filterLabel());
            refreshLogs();
        });
        criteria.addView(reset);
        LinearLayout actions = new LinearLayout(this);
        Button keep = button("留存 " + retention + " 天", false);
        retentionLabel = keep;
        Button clear = button("清空日志", false);
        actions.addView(keep, new LinearLayout.LayoutParams(0, -2, 1));
        actions.addView(clear, new LinearLayout.LayoutParams(0, -2, 1));
        extra.addView(actions);
        keep.setOnClickListener(v -> retentionDialog());
        clear.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("清空所有本机日志？")
                .setMessage("这会删除全部日志记录，保留权限和净化设置。")
                .setNegativeButton("取消", null)
                .setPositiveButton("清空", (d, which) -> worker.execute(() -> {
                    log.clear();
                    ui.post(this::refreshLogs);
                })).show());
        Button export = button("导出当前筛选", false);
        export.setOnClickListener(v -> exportLogs());
        extra.addView(export);
        extra.addView(text("导出保存在 " + LogExport.DIRECTORY, 13, SECONDARY, false));
        Button logLocation = button("查看本机日志位置", false);
        logLocation.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("日志位置")
                .setMessage("导出文件\n" + LogExport.DIRECTORY + "\n\n应用私有数据库\n"
                        + getDatabasePath("privacy_log.db").getAbsolutePath())
                .setPositiveButton("完成", null).show());
        extra.addView(logLocation);
        body.addView(tools);
        logCount = text("正在读取", 13, SECONDARY, true);
        body.addView(logCount);
        entries = stack();
        body.addView(entries);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                query = s.toString();
                refreshLogs();
            }
            @Override public void afterTextChanged(Editable editable) {}
        });
        risks.setOnItemSelectedListener(items(i -> {
            riskFilter = i == 0 ? null : PrivacyLog.Status.values()[i - 1];
            filterButton.setText(filterLabel());
            refreshLogs();
        }));
        range.setOnItemSelectedListener(items(i -> {
            window = i;
            filterButton.setText(filterLabel());
            dates.setVisibility(window == 3 ? View.VISIBLE : View.GONE);
            refreshLogs();
        }));
        refreshLogs();
    }

    private void chooseLogKind(Runnable applyChoice) {
        LinearLayout content = stack();
        content.setPadding(dp(16), dp(4), dp(16), 0);
        EditText search = new EditText(this);
        search.setSingleLine(true);
        search.setHint("搜索事件类型");
        search.setContentDescription("搜索事件类型");
        search.setTextSize(15);
        search.setMinHeight(dp(48));
        content.addView(search);
        ListView choices = new ListView(this);
        content.addView(choices, new LinearLayout.LayoutParams(-1, dp(240)));
        ArrayAdapter<String> labels = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1);
        choices.setAdapter(labels);
        ArrayList<Kind> visible = new ArrayList<>();
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("选择事件类型")
                .setView(content).setNegativeButton("取消", null).create();
        SearchAction update = query -> {
            visible.clear();
            labels.clear();
            visible.add(null);
            labels.add("全部事件类型");
            for (Kind candidate : Kind.values()) {
                if (PrivacyLog.matchesSearch(candidate, Outcome.OBSERVED, query)) {
                    visible.add(candidate);
                    labels.add(candidate.label());
                }
            }
        };
        update.run("");
        choices.setOnItemClickListener((parent, view, position, id) -> {
            kind = visible.get(position);
            dialog.dismiss();
            applyChoice.run();
        });
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { update.run(s.toString()); }
            @Override public void afterTextChanged(Editable editable) {}
        });
        dialog.show();
        dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
    }

    private String filterLabel() {
        int active = (kind == null ? 0 : 1) + (riskFilter == null ? 0 : 1) + (window == 1 ? 0 : 1);
        String title = filtersExpanded ? "收起筛选" : "筛选";
        return active == 0 ? title : title + " · " + active;
    }

    private String alertLabel() {
        int level = PrivacyAlerts.level(this);
        String label = "风险提醒 · " + PrivacyAlerts.LEVELS[level];
        return level != 0 && !PrivacyAlerts.canNotify(this) ? label + "，系统未允许通知" : label;
    }

    private void exportLogs() {
        long now = System.currentTimeMillis();
        long start = window == 0 ? startOfDay(now)
                : window == 1 ? startOfDay(now - 6 * DAY) : window == 3 ? customStart : 0;
        long end = window == 3 ? customEnd : 0;
        Kind selected = kind;
        PrivacyLog.Status status = riskFilter;
        String terms = query;
        DateFormat dates = DateFormat.getDateInstance(DateFormat.SHORT);
        String dateLabel = window == 3 ? dates.format(new Date(customStart)) + " 至 "
                + dates.format(new Date(customEnd)) : LOG_WINDOWS[window];
        new AlertDialog.Builder(this).setTitle("导出脱敏日志？")
                .setMessage(dateLabel + " · " + (selected == null ? "全部事件" : selected.label())
                        + " · " + (status == null ? "全部状态" : status.label)
                        + (terms.isEmpty() ? "" : "\n搜索条件：" + terms)
                        + "\n\n最多导出 10,000 条到下载目录。公开分享前可先检查文件。")
                .setNegativeButton("取消", null)
                .setPositiveButton("导出", (dialog, which) -> worker.execute(() -> {
                    String message;
                    try {
                        message = "已保存到 " + LogExport.save(this,
                                log.exportRows(start, end, selected, status, terms));
                    } catch (java.io.IOException | RuntimeException failure) {
                        message = "导出失败，请检查系统下载目录是否可用。";
                    }
                    String result = message;
                    ui.post(() -> {
                        if (!isFinishing()) new AlertDialog.Builder(this).setMessage(result)
                                .setPositiveButton("完成", null).show();
                    });
                })).show();
    }

    private void retentionDialog() {
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setHint("1 到 90 天");
        input.setText(Integer.toString(retention));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("日志留存天数")
                .setMessage("更短的窗口会清除超期日志。")
                .setView(input).setNegativeButton("取消", null).setPositiveButton("保存", null).create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                int days = Integer.parseInt(input.getText().toString().trim());
                if (days < 1 || days > 90) throw new NumberFormatException();
                worker.execute(() -> {
                    log.setRetentionDays(days);
                    ui.post(this::refreshLogs);
                });
                dialog.dismiss();
            } catch (NumberFormatException invalid) {
                input.setError("请输入 1 到 90");
            }
        }));
        dialog.show();
    }

    private void dateDialog(boolean start, Button from, Button to) {
        Calendar calendar = Calendar.getInstance();
        calendar.setTimeInMillis(start ? customStart : customEnd);
        new DatePickerDialog(this, (picker, y, m, d) -> {
            Calendar selected = Calendar.getInstance();
            selected.clear();
            selected.set(y, m, d);
            if (start) {
                customStart = selected.getTimeInMillis();
                customEnd = Math.max(customEnd, endOfDay(customStart));
            } else {
                customEnd = endOfDay(selected.getTimeInMillis());
                customStart = Math.min(customStart, startOfDay(customEnd));
            }
            setDateLabels(from, to);
            refreshLogs();
        }, calendar.get(Calendar.YEAR), calendar.get(Calendar.MONTH),
                calendar.get(Calendar.DAY_OF_MONTH)).show();
    }

    private void setDateLabels(Button from, Button to) {
        DateFormat dates = DateFormat.getDateInstance(DateFormat.SHORT);
        from.setText("开始 " + dates.format(new Date(customStart)));
        to.setText("结束 " + dates.format(new Date(customEnd)));
    }

    private static long startOfDay(long millis) {
        Calendar day = Calendar.getInstance();
        day.setTimeInMillis(millis);
        day.set(Calendar.HOUR_OF_DAY, 0);
        day.set(Calendar.MINUTE, 0);
        day.set(Calendar.SECOND, 0);
        day.set(Calendar.MILLISECOND, 0);
        return day.getTimeInMillis();
    }

    private static long endOfDay(long millis) {
        Calendar day = Calendar.getInstance();
        day.setTimeInMillis(startOfDay(millis));
        day.add(Calendar.DAY_OF_YEAR, 1);
        return day.getTimeInMillis() - 1;
    }

    private void refreshLogs() {
        if (page != 2 || entries == null || isFinishing()) return;
        int revision = ++loadRevision;
        int run = generation;
        long now = System.currentTimeMillis();
        long start = window == 0 ? startOfDay(now)
                : window == 1 ? startOfDay(now - 6 * DAY)
                : window == 3 ? customStart : 0;
        long end = window == 3 ? customEnd : 0;
        Kind selected = kind;
        PrivacyLog.Status selectedRisk = riskFilter;
        String terms = query;
        ui.postDelayed(() -> {
            if (revision != loadRevision || run != generation || isFinishing()) return;
            worker.execute(() -> {
                List<PrivacyLog.Entry> list = log.list(start, end, selected, selectedRisk, terms);
                int keep = log.getRetentionDays();
                ui.post(() -> {
                    if (revision == loadRevision && run == generation && !isFinishing()) {
                        retention = keep;
                        retentionLabel.setText("留存 " + keep + " 天");
                        displayLogs(list);
                    }
                });
            });
        }, 180);
    }

    private void displayLogs(List<PrivacyLog.Entry> results) {
        entries.removeAllViews();
        logCount.setText(results.size() == PrivacyLog.MAX_RESULTS
                ? "显示最近 " + results.size() + " 条，可缩小筛选范围" : results.size() + " 条记录");
        if (results.isEmpty()) {
            entries.addView(cardText("没有符合条件的记录。"));
            return;
        }
        DateFormat today = new SimpleDateFormat("'今天' HH:mm", Locale.getDefault());
        DateFormat recent = new SimpleDateFormat("M/d HH:mm", Locale.getDefault());
        long start = startOfDay(System.currentTimeMillis());
        for (PrivacyLog.Entry entry : results) {
            LinearLayout row = card();
            row.setMinimumHeight(dp(48));
            row.setFocusable(true);
            TextView heading = text(entry.kind.label(), 15, INK, true);
            row.addView(heading);
            PrivacyLog.Status status = PrivacyLog.status(entry.kind, entry.outcome);
            int color = status == PrivacyLog.Status.RISK ? 0xff8e371c
                    : status == PrivacyLog.Status.HANDLED ? ACCENT : SECONDARY;
            String time = (entry.timestampMillis >= start ? today : recent)
                    .format(new Date(entry.timestampMillis));
            String summary = PrivacyLog.displayOutcome(entry.kind, entry.outcome) + " · " + time;
            row.addView(text(summary, 13, color, false));
            row.setContentDescription(entry.kind.label() + "，" + summary + "，查看详情");
            row.setOnClickListener(v -> showLogDetails(entry));
            entries.addView(row);
        }
    }

    private void showLogDetails(PrivacyLog.Entry entry) {
        DateFormat dates = new SimpleDateFormat("yyyy/MM/dd HH:mm:ss XXX", Locale.getDefault());
        String context = dates.format(new Date(entry.timestampMillis)) + "\n"
                + PrivacyLog.status(entry.kind, entry.outcome).label + " · " + entry.kind.layer()
                + (entry.claudeVersion > 0 ? "\nClaude 版本 " + entry.claudeVersion : "")
                + "\n事件代码 " + entry.kind.name();
        new AlertDialog.Builder(this).setTitle(entry.kind.label())
                .setMessage(PrivacyLog.displayOutcome(entry.kind, entry.outcome) + "\n"
                        + PrivacyLog.evidence(entry.kind, entry.outcome) + "\n\n" + context)
                .setPositiveButton("完成", null).show();
    }

    private interface ToggleAction { void onToggle(boolean checked); }
    private interface ItemAction { void onSelection(int index); }
    private interface SearchAction { void run(String query); }
    private interface Action { void run() throws IOException; }

    private AdapterView.OnItemSelectedListener items(ItemAction action) {
        return new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View v, int index, long id) {
                action.onSelection(index);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        };
    }

    private Spinner spinner(List<String> values) {
        Spinner spinner = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, values);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        spinner.setMinimumHeight(dp(48));
        return spinner;
    }

    private Switch addToggle(LinearLayout parent, String title, String hint,
                             boolean checked, ToggleAction action) {
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setMinimumHeight(dp(48));
        top.addView(text(title, 16, INK, true), new LinearLayout.LayoutParams(0, -2, 1));
        Switch toggle = new Switch(this);
        toggle.setShowText(false);
        toggle.setMinimumWidth(dp(52));
        toggle.setContentDescription(title);
        toggle.setChecked(checked);
        toggle.setOnCheckedChangeListener((view, value) -> action.onToggle(value));
        top.addView(toggle);
        parent.addView(top);
        parent.addView(text(hint, 14, SECONDARY, false));
        gap(parent, 8);
        return toggle;
    }

    private void section(String title, String subtitle) {
        body.addView(text(title, 18, INK, true));
        body.addView(text(subtitle, 14, SECONDARY, false));
        gap(body, 12);
    }

    private LinearLayout cardText(String text) {
        LinearLayout card = card();
        card.addView(text(text, 14, SECONDARY, false));
        return card;
    }

    private LinearLayout card() {
        LinearLayout card = stack();
        card.setBackground(rounded(PANEL, 17));
        card.setPadding(dp(15), dp(12), dp(15), dp(12));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(9);
        card.setLayoutParams(params);
        return card;
    }

    private LinearLayout stack() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private TextView text(String value, int size, int color, boolean strong) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextSize(size);
        text.setTextColor(color);
        if (strong) text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        text.setLineSpacing(dp(2), 1);
        return text;
    }

    private LinearLayout tabRow() {
        LinearLayout row = new LinearLayout(this);
        row.setBaselineAligned(false);
        row.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setCollectionInfo(AccessibilityNodeInfo.CollectionInfo.obtain(
                        1, row.getChildCount(), false, AccessibilityNodeInfo.CollectionInfo.SELECTION_MODE_SINGLE));
            }
        });
        return row;
    }

    private View navigationTab(String label, boolean selected, int index, boolean secondary) {
        FrameLayout tab = new FrameLayout(this);
        tab.setMinimumHeight(dp(48));
        tab.setFocusable(true);
        tab.setSelected(selected);
        tab.setContentDescription(label);
        tab.setBackground(new RippleDrawable(ColorStateList.valueOf(PALE), null, rounded(PANEL, 4)));
        TextView title = text(label, secondary ? 14 : 16, selected ? ACCENT : SECONDARY, selected);
        title.setGravity(Gravity.CENTER);
        title.setMinimumHeight(dp(48));
        title.setPadding(dp(4), dp(5), dp(4), dp(8));
        title.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        tab.addView(title, new FrameLayout.LayoutParams(-1, -1));
        View indicator = new View(this);
        indicator.setBackgroundColor(selected ? ACCENT : Color.TRANSPARENT);
        tab.addView(indicator, new FrameLayout.LayoutParams(-1, dp(secondary ? 2 : 3), Gravity.BOTTOM));
        tab.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName("android.app.ActionBar$Tab");
                info.setCollectionItemInfo(AccessibilityNodeInfo.CollectionItemInfo.obtain(0, 1, index, 1, false, selected));
            }
        });
        return tab;
    }

    private Button button(String label, boolean primary) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(label);
        button.setTextSize(14);
        button.setMinHeight(dp(48));
        int[][] states = {{-android.R.attr.state_enabled}, {}};
        button.setTextColor(new ColorStateList(states, new int[]{SECONDARY, primary ? PANEL : ACCENT}));
        button.setBackgroundTintList(new ColorStateList(states,
                new int[]{Color.rgb(222, 229, 225), primary ? ACCENT : PALE}));
        return button;
    }

    private GradientDrawable rounded(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private void gap(ViewGroup group, int amount) {
        group.addView(new View(this), new LinearLayout.LayoutParams(-1, dp(amount)));
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
