package dev.phoneroot.claudeprivacy;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class PrivatePickerActivity extends Activity {
    private static final int PICK_DOCUMENT = 60;
    private static final int PICK_CONTENT = 61;
    private static final int LIMIT = 8;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private boolean checking;
    private boolean importing;
    private volatile boolean cancelled;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        setResult(RESULT_CANCELED);
        String action = getIntent().getAction();
        importing = Intent.ACTION_SEND.equals(action) || Intent.ACTION_SEND_MULTIPLE.equals(action);
        if (importing) {
            showImport();
            return;
        }
        String caller = getCallingPackage();
        checking = GuardSettings.OWN.equals(caller)
                && getIntent().getBooleanExtra(GuardSettings.CHECK_ONLY, false);
        if (!GuardSettings.APP.equals(caller) && !checking) {
            finish();
            return;
        }
        if (getIntent().getBooleanExtra(GuardSettings.REJECT_CAPTURE, false)) {
            record(PrivacyLog.Kind.MEDIA_ACCESS, PrivacyLog.Outcome.BLOCKED);
            render("请选择现有媒体", "相机直拍无法经过此净化流程。请拍好后从文件选择器添加。", false);
            return;
        }
        ArrayList<Uri> prepared = checking ? new ArrayList<>() : PreparedAttachments.read(this);
        String pendingProblem = prepared.isEmpty() ? null : handoffProblem(prepared);
        if (!prepared.isEmpty() && pendingProblem == null) {
            render("已准备 " + prepared.size() + " 个附件", "将本机处理后的副本加入当前对话。",
                    false, "添加已准备附件", () -> addPrepared(prepared), "选择其他文件", this::showSources);
            return;
        }
        if (state != null && state.getBoolean("working")) {
            showSources("应用恢复时未保留处理中的文件，请重新选择。");
        } else if (pendingProblem != null) {
            showSources(pendingProblem);
        } else showSources();
    }

    private boolean working;

    private void showImport() {
        ArrayList<Uri> attachments = collect(getIntent(), true);
        if (attachments.isEmpty()) {
            render("没有可读取的附件", "请从文件或相册分享 1 到 8 个文件。", false);
            return;
        }
        render("准备 " + attachments.size() + " 个附件",
                "照片和视频将移除元数据。处理后的附件暂存在本机，可从 Claude 的「文件」入口添加。",
                false, "处理并暂存", () -> begin(attachments), null, null);
    }

    private String handoffProblem(ArrayList<Uri> attachments) {
        boolean multiple = getIntent().getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false);
        if (!multiple && attachments.size() > 1) {
            return "当前 Claude 入口一次只接收一个文件，已准备的附件仍在暂存区。";
        }
        String accepted = getIntent().getType();
        String[] alternatives = getIntent().getStringArrayExtra(Intent.EXTRA_MIME_TYPES);
        for (Uri uri : attachments) {
            String type = getContentResolver().getType(uri);
            if (!allowsHandoff(uri, type)) {
                return "当前隐私设置限制了这批暂存附件。你可以检查附件开关，或重新处理后再添加。";
            }
            if ((accepted != null && !ClipDescription.compareMimeTypes(type, accepted))
                    || !matchesAnyMime(type, alternatives)) {
                return "当前 Claude 入口不接收这批暂存附件的格式，副本仍在暂存区。";
            }
        }
        return null;
    }

    private static boolean matchesAnyMime(String type, String[] alternatives) {
        if (alternatives == null || alternatives.length == 0) return true;
        for (String alternative : alternatives) {
            if (alternative != null && ClipDescription.compareMimeTypes(type, alternative)) return true;
        }
        return false;
    }

    private boolean allowsHandoff(Uri uri, String type) {
        return AttachmentProvider.allowsRead(this, uri, type);
    }

    private void addPrepared(ArrayList<Uri> prepared) {
        if (!prepared.isEmpty() && handoffProblem(prepared) == null
                && PreparedAttachments.claimForDelivery(this, prepared)) {
            deliver(prepared);
            return;
        }
        showSources("暂存附件已更新或不可用，你可以重新选择文件。");
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("working", working);
        super.onSaveInstanceState(state);
    }

    private void showSources() {
        showSources("文件会在本机处理后交给 Claude。");
    }

    private void showSources(String message) {
        render("保护附件", message, false, "浏览本机文件", () -> pick(PICK_DOCUMENT),
                "从其他应用选择", () -> pick(PICK_CONTENT));
    }

    private void pick(int source) {
        if (source == PICK_DOCUMENT) {
            launch(fileRequest(Intent.ACTION_OPEN_DOCUMENT), source);
            return;
        }
        Intent request = fileRequest(Intent.ACTION_GET_CONTENT);
        PackageManager packages = getPackageManager();
        List<ResolveInfo> resolved = packages.queryIntentActivities(request, PackageManager.MATCH_DEFAULT_ONLY);
        ArrayList<ComponentName> targets = new ArrayList<>();
        ArrayList<CharSequence> names = new ArrayList<>();
        ResolveInfo system = packages.resolveActivity(fileRequest(Intent.ACTION_OPEN_DOCUMENT),
                PackageManager.MATCH_DEFAULT_ONLY);
        String systemPackage = system != null && system.activityInfo != null
                ? system.activityInfo.packageName : "";
        for (ResolveInfo info : resolved) {
            if (info.activityInfo == null) continue;
            String name = info.activityInfo.packageName;
            if (getPackageName().equals(name) || systemPackage.equals(name)) continue;
            targets.add(new ComponentName(name, info.activityInfo.name));
            names.add(info.loadLabel(packages));
        }
        if (targets.isEmpty()) {
            showSources("没有其他应用提供此类文件，可尝试浏览本机文件或从来源应用分享给 Claude 隐私。");
            return;
        }
        new AlertDialog.Builder(this).setTitle("选择文件来源")
                .setItems(names.toArray(new CharSequence[0]), (dialog, index) ->
                        launch(request.setComponent(targets.get(index)), PICK_CONTENT))
                .setNegativeButton("取消", null).show();
    }

    private Intent fileRequest(String action) {
        Intent request = new Intent(action)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        String type = getIntent().getType();
        request.setType(type == null ? "*/*" : type);
        String[] mimes = getIntent().getStringArrayExtra(Intent.EXTRA_MIME_TYPES);
        if (mimes != null) request.putExtra(Intent.EXTRA_MIME_TYPES, mimes);
        request.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,
                getIntent().getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false));
        return request;
    }

    private void launch(Intent request, int source) {
        try {
            startActivityForResult(request, source);
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            showSources("该文件来源不可用，可以试试另一个入口。");
        }
    }

    @Override protected void onActivityResult(int requestCode, int result, Intent data) {
        super.onActivityResult(requestCode, result, data);
        if (requestCode != PICK_DOCUMENT && requestCode != PICK_CONTENT) return;
        if (result != RESULT_OK || data == null) {
            showSources("没有收到文件，可以重新选择。");
            return;
        }
        ArrayList<Uri> sources = collect(data, false);
        if (sources.isEmpty()) {
            showSources("文件来源没有返回可用文件，请一次选择 1 到 8 个文件。");
            return;
        }
        record(requestCode == PICK_DOCUMENT ? PrivacyLog.Kind.MEDIA_SOURCE_DOCUMENT
                : PrivacyLog.Kind.MEDIA_SOURCE_CONTENT, PrivacyLog.Outcome.OBSERVED);
        begin(sources);
    }

    private static ArrayList<Uri> collect(Intent intent, boolean share) {
        Set<Uri> files = new LinkedHashSet<>();
        try {
            if (intent.getData() != null) files.add(intent.getData());
            ClipData clip = intent.getClipData();
            if (clip != null) {
                if (clip.getItemCount() > LIMIT) return new ArrayList<>();
                for (int i = 0; i < clip.getItemCount(); i++) files.add(clip.getItemAt(i).getUri());
            }
            if (share && intent.hasExtra(Intent.EXTRA_STREAM)) {
                if (Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction())) {
                    ArrayList<Uri> streams = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
                    if (streams == null || streams.size() > LIMIT) return new ArrayList<>();
                    files.addAll(streams);
                } else {
                    files.add((Uri) intent.getParcelableExtra(Intent.EXTRA_STREAM));
                }
            }
            if (files.size() > LIMIT) return new ArrayList<>();
            for (Uri file : files) {
                if (file == null || !ContentResolver.SCHEME_CONTENT.equals(file.getScheme())) {
                    return new ArrayList<>();
                }
            }
            return new ArrayList<>(files);
        } catch (RuntimeException malformed) {
            return new ArrayList<>();
        }
    }

    private void begin(ArrayList<Uri> sources) {
        working = true;
        render("正在本机处理", "视频可能需要更长时间。原文件保持原样。", true);
        worker.execute(() -> process(sources));
    }

    private void process(ArrayList<Uri> sources) {
        File job = null;
        ArrayList<Uri> clean = new ArrayList<>();
        try {
            job = AttachmentProvider.newJob(this);
            int index = 0;
            for (Uri source : sources) {
                if (cancelled) throw new IOException("已取消");
                clean.add(AttachmentProvider.forFile(processOne(source, job, ++index)));
            }
            File completedJob = job;
            runOnUiThread(() -> {
                if (cancelled || isFinishing()) {
                    AttachmentProvider.eraseJob(completedJob);
                    return;
                }
                if (importing) {
                    try {
                        PreparedAttachments.stage(this, clean);
                        render("已暂存 " + clean.size() + " 个附件",
                                "回到 Claude，打开「文件」，选择「添加已准备附件」。", false);
                    } catch (IOException failure) {
                        AttachmentProvider.eraseJob(completedJob);
                        render("未能暂存附件", "请重新分享文件再试一次。", false);
                    }
                } else {
                    for (Uri uri : clean) {
                        if (allowsHandoff(uri, getContentResolver().getType(uri))) continue;
                        AttachmentProvider.eraseJob(completedJob);
                        working = false;
                        showSources("附件选项已改变，请按当前设置重新处理文件。");
                        return;
                    }
                    deliver(clean);
                }
            });
        } catch (IOException | RuntimeException failure) {
            AttachmentProvider.eraseJob(job);
            runOnUiThread(() -> {
                if (!cancelled && !isFinishing()) {
                    working = false;
                    String message = "文件类型不受支持、权限已关闭，或系统无法完成净化。没有原文件交给 Claude。";
                    if (importing) render("附件未交付", message, false);
                    else showSources(message);
                }
            });
        }
    }

    private File processOne(Uri source, File job, int index) throws IOException {
        ContentResolver resolver = getContentResolver();
        if (!ContentResolver.SCHEME_CONTENT.equals(source.getScheme())) {
            throw new IOException("Content URI required");
        }
        String mime = resolver.getType(source);
        mime = mime == null ? "" : mime.toLowerCase(Locale.ROOT);
        try (InputStream input = resolver.openInputStream(source)) {
            if (input == null) throw new IOException("Unreadable file");
            return processOpened(source, job, index, mime, input);
        }
    }

    private File processOpened(Uri source, File job, int index, String mime, InputStream input)
            throws IOException {
        byte[] head = readHead(input);
        PrivacyLog.Kind kind = mediaKind(mime, head);
        if (kind == PrivacyLog.Kind.VIDEO && GuardSettings.get(this, GuardSettings.VIDEO_MUTE)) {
            kind = PrivacyLog.Kind.VIDEO_MUTED;
        }
        String name;
        File generated;
        try {
            switch (kind) {
                case PHOTO:
                    enforce(GuardSettings.PHOTO);
                    MediaSanitizer.Result photo = MediaSanitizer.sanitize(this, source, mime, job);
                    generated = photo.file;
                    name = "Photo-" + index + ("image/png".equals(photo.mimeType) ? ".png" : ".jpg");
                    break;
                case VIDEO: case VIDEO_MUTED:
                    enforce(GuardSettings.VIDEO);
                    boolean removeAudio = kind == PrivacyLog.Kind.VIDEO_MUTED;
                    generated = VideoSanitizer.sanitize(this, source, job, removeAudio);
                    name = (removeAudio ? "SilentVideo-" : "Video-") + index + ".mp4";
                    break;
                default:
                    enforce(GuardSettings.DOCUMENT);
                    String suffix = documentSuffix(mime, head);
                    name = "Document-" + index + DocumentSanitizer.outputSuffix(suffix);
                    generated = new File(job, name);
                    if (".pdf".equals(suffix) || ".docx".equals(suffix)) {
                        File staging = File.createTempFile("document-input-", ".tmp", job);
                        try {
                            copyDocument(input, head, staging);
                            DocumentSanitizer.sanitize(staging, generated, suffix);
                        } finally {
                            if (!staging.delete()) throw new IOException("Could not clear private conversion input");
                        }
                        record(PrivacyLog.Kind.DOCUMENT, PrivacyLog.Outcome.SUCCEEDED);
                    } else {
                        copyDocument(input, head, generated);
                        verifyText(generated);
                    }
                    break;
            }
            File output = new File(job, name);
            if (!generated.equals(output) && !generated.renameTo(output)) {
                throw new IOException("Could not finalize safe file");
            }
            if (output.length() == 0) throw new IOException("Empty file");
            record(kind, PrivacyLog.Outcome.SUCCEEDED);
            return output;
        } catch (SecurityException blocked) {
            record(kind, PrivacyLog.Outcome.BLOCKED);
            throw blocked;
        } catch (RuntimeException | IOException failure) {
            record(kind, PrivacyLog.Outcome.FAILED);
            throw failure;
        }
    }

    private void enforce(String setting) {
        if (!GuardSettings.get(this, setting)) throw new SecurityException("Attachment type disabled");
    }

    private static byte[] readHead(InputStream input) throws IOException {
        byte[] bytes = new byte[64];
        int end = 0;
        while (end < bytes.length) {
            int count = input.read(bytes, end, bytes.length - end);
            if (count <= 0) break;
            end += count;
        }
        return java.util.Arrays.copyOf(bytes, end);
    }

    private static PrivacyLog.Kind mediaKind(String mime, byte[] head) throws IOException {
        if (head.length < 3) throw new IOException("Empty attachment");
        String ascii = new String(head, StandardCharsets.ISO_8859_1);
        boolean imageMagic = (head[0] & 255) == 255 && (head[1] & 255) == 216
                || ascii.startsWith("\u0089PNG") || ascii.startsWith("GIF87a") || ascii.startsWith("GIF89a")
                || (ascii.startsWith("RIFF") && ascii.length() >= 12 && ascii.substring(8, 12).equals("WEBP"));
        if (imageMagic) return PrivacyLog.Kind.PHOTO;
        if (ascii.length() >= 12 && ascii.substring(4, 8).equals("ftyp")) {
            String brand = ascii.substring(8, 12);
            return brand.matches("heic|heix|hevc|hevx|mif1|msf1|avif|avis")
                    ? PrivacyLog.Kind.PHOTO : PrivacyLog.Kind.VIDEO;
        }
        if (mime.startsWith("image/")) return PrivacyLog.Kind.PHOTO;
        if (mime.startsWith("video/") || ascii.startsWith("\u001a\u0045\u00df\u00a3")) {
            return PrivacyLog.Kind.VIDEO;
        }
        return PrivacyLog.Kind.MEDIA_ACCESS;
    }

    private static String documentSuffix(String mime, byte[] head) throws IOException {
        String prefix = new String(head, StandardCharsets.ISO_8859_1);
        if (prefix.startsWith("%PDF-")) return ".pdf";
        if (mime.equals("application/vnd.openxmlformats-officedocument.wordprocessingml.document")
                && prefix.startsWith("PK\u0003\u0004")) return ".docx";
        switch (mime) {
            case "text/plain": return checkedText(head, ".txt");
            case "text/csv": return checkedText(head, ".csv");
            case "application/json": return checkedText(head, ".json");
            default: throw new IOException("Unrecognized file type");
        }
    }

    private static String checkedText(byte[] head, String suffix) throws IOException {
        for (byte b : head) {
            int v = b & 255;
            if (v == 0 || (v < 32 && v != 9 && v != 10 && v != 13)) {
                throw new IOException("Unrecognized text file");
            }
        }
        return suffix;
    }

    private void copyDocument(InputStream input, byte[] head, File output) throws IOException {
        try (FileOutputStream stream = new FileOutputStream(output)) {
            stream.write(head);
            byte[] buffer = new byte[64 * 1024];
            long bytes = head.length;
            int count;
            while ((count = input.read(buffer)) >= 0) {
                if (cancelled || (bytes += count) > DocumentSanitizer.INPUT_LIMIT) {
                    throw new IOException("File too large or cancelled");
                }
                stream.write(buffer, 0, count);
            }
        }
    }

    private static void verifyText(File document) throws IOException {
        try (java.io.Reader reader = new java.io.InputStreamReader(
                new java.io.FileInputStream(document), StandardCharsets.UTF_8.newDecoder())) {
            char[] buffer = new char[8192];
            int read;
            while ((read = reader.read(buffer)) != -1) {
                for (int i = 0; i < read; i++) {
                    char c = buffer[i];
                    if (c < 32 && c != '\n' && c != '\r' && c != '\t') {
                        throw new IOException("Unrecognized text file");
                    }
                }
            }
        }
    }

    private void deliver(ArrayList<Uri> uris) {
        if (!checking) {
            try {
                AttachmentProvider.markDelivered(this, uris);
            } catch (IOException unavailable) {
                render("未交付附件", "无法登记本机副本。Claude 未获得此批文件。", false);
                return;
            }
        }
        Uri first = uris.get(0);
        Intent result = new Intent().addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if (uris.size() == 1) {
            result.setData(first);
        } else {
            java.util.LinkedHashSet<String> types = new java.util.LinkedHashSet<>();
            for (Uri uri : uris) types.add(getContentResolver().getType(uri));
            ClipData clip = new ClipData("受保护的附件", types.toArray(new String[0]),
                    new ClipData.Item(first));
            for (int i = 1; i < uris.size(); i++) clip.addItem(new ClipData.Item(uris.get(i)));
            result.setClipData(clip);
        }
        setResult(RESULT_OK, result);
        finish();
    }

    private void record(PrivacyLog.Kind kind, PrivacyLog.Outcome outcome) {
        PrivacyLog log = new PrivacyLog(this);
        try { log.add(kind, outcome); } finally { log.close(); }
    }

    private void render(String title, String message, boolean active) {
        render(title, message, active, null, null, null, null);
    }

    private void render(String title, String message, boolean active, String first, Runnable firstAction,
                        String second, Runnable secondAction) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        int padding = Math.round(20 * getResources().getDisplayMetrics().density);
        box.setPadding(padding, padding, padding, padding);
        TextView heading = new TextView(this);
        heading.setText(title);
        heading.setTextSize(20);
        box.addView(heading);
        TextView detail = new TextView(this);
        detail.setText(message);
        detail.setTextSize(15);
        box.addView(detail);
        if (active) box.addView(new ProgressBar(this));
        if (firstAction != null) addAction(box, first, firstAction);
        if (secondAction != null) addAction(box, second, secondAction);
        Button cancel = new Button(this);
        cancel.setText(active ? "取消处理" : "返回");
        cancel.setOnClickListener(view -> { cancelled = true; finish(); });
        cancel.setMinHeight(touchHeight());
        box.addView(cancel);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(box);
        setContentView(scroll);
    }

    private void addAction(LinearLayout box, String label, Runnable action) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setMinHeight(touchHeight());
        button.setText(label);
        button.setOnClickListener(view -> action.run());
        box.addView(button);
    }

    private int touchHeight() {
        return Math.round(48 * getResources().getDisplayMetrics().density);
    }

    @Override protected void onDestroy() {
        cancelled = true;
        worker.shutdownNow();
        super.onDestroy();
    }
}
