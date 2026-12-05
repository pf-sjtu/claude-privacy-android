package dev.phoneroot.claudeprivacy;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.regex.Pattern;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** Removes the Custom Tabs builder's automatic language hint from public help launches. */
final class BrowserLanguage {
    static final String HEADERS = "com.android.browser.headers";
    static final String LANGUAGE = "Accept-Language";
    private static final String SESSION = "android.support.customtabs.extra.SESSION";
    private static final String GENERATED = "claudeprivacy.browser_language.generated";
    private static final Pattern ARTICLE = Pattern.compile("/articles/[0-9]+(?:-[a-zA-Z0-9-]+)?/?");

    private BrowserLanguage() {}

    static void install(ClassLoader loader, GuardEntry guard) {
        try {
            Class<?> builder = loader.loadClass("b15.f");
            Class<?> launch = loader.loadClass("io.sentry.internal.debugmeta.d");
            Field draft = builder.getField("DW");
            Field overrides = builder.getField("F0");
            Field launchIntent = launch.getField("X");
            Method build = builder.getDeclaredMethod("C");
            Method open = launch.getDeclaredMethod("BK", Context.class, Uri.class);
            XposedBridge.hookMethod(build, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam call) throws IllegalAccessException {
                    Intent intent = (Intent) draft.get(call.thisObject);
                    Bundle extras = (Bundle) overrides.get(call.thisObject);
                    boolean replacesHeaders = extras != null && extras.containsKey(HEADERS);
                    Bundle current = replacesHeaders ? extras.getBundle(HEADERS) : intent.getBundleExtra(HEADERS);
                    if (replacesHeaders) XposedHelpers.removeAdditionalInstanceField(intent, GENERATED);
                    if (!hasLanguage(current)) call.setObjectExtra(GENERATED, intent);
                }

                @Override protected void afterHookedMethod(MethodHookParam call) throws IllegalAccessException {
                    Object original = call.getObjectExtra(GENERATED);
                    if (original == null || call.hasThrowable() || call.getResult() == null
                            || launchIntent.get(call.getResult()) != original) return;
                    Intent intent = (Intent) original;
                    Bundle headers = intent.getBundleExtra(HEADERS);
                    String value = headers == null ? null : headers.getString(LANGUAGE);
                    if (intent.hasExtra(SESSION) && value != null) {
                        XposedHelpers.setAdditionalInstanceField(intent, GENERATED, new Hint(headers, value));
                    }
                }
            });
            XposedBridge.hookMethod(open, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam call) throws IllegalAccessException {
                    Uri uri = (Uri) call.args[1];
                    if (uri == null || !matches(uri.getScheme(), uri.getEncodedAuthority(), uri.getEncodedPath(),
                            uri.getEncodedQuery(), uri.getEncodedFragment())) return;
                    Context context = (Context) call.args[0];
                    if (context == null || !GuardSettings.APP.equals(context.getPackageName())
                            || !guard.enabled(GuardSettings.BROWSER_LANGUAGE)) return;
                    Object original = launchIntent.get(call.thisObject);
                    if (original instanceof Intent
                            && XposedHelpers.getAdditionalInstanceField(original, GENERATED) instanceof Hint) {
                        call.args[0] = new ContextWrapper(context) {
                            @Override public void startActivity(Intent intent, Bundle options) {
                                Intent outgoing = intent == original && uri.equals(intent.getData())
                                        ? withoutGeneratedLanguage(intent) : intent;
                                super.startActivity(outgoing, options);
                                if (outgoing != intent) guard.observe("BROWSER_LANGUAGE_APPLIED");
                            }
                        };
                    }
                }
            });
        } catch (ReflectiveOperationException unavailable) {
            throw new IllegalStateException("Browser language gate unavailable", unavailable);
        }
    }

    private static boolean hasLanguage(Bundle headers) {
        if (headers == null) return false;
        for (String key : headers.keySet()) {
            if (LANGUAGE.equalsIgnoreCase(key)) return true;
        }
        return false;
    }

    private static Intent withoutGeneratedLanguage(Intent intent) {
        Object marker = XposedHelpers.getAdditionalInstanceField(intent, GENERATED);
        if (!(marker instanceof Hint) || !Intent.ACTION_VIEW.equals(intent.getAction())
                || !intent.hasExtra(SESSION)) return intent;
        Hint hint = (Hint) marker;
        Bundle headers = intent.getBundleExtra(HEADERS);
        if (headers != hint.headers || !hint.value.equals(headers.getString(LANGUAGE))) return intent;
        Intent copy = new Intent(intent);
        Bundle filtered = new Bundle(headers);
        filtered.remove(LANGUAGE);
        if (filtered.isEmpty()) copy.removeExtra(HEADERS);
        else copy.putExtra(HEADERS, filtered);
        return copy;
    }

    static boolean matches(String scheme, String authority, String path, String query, String fragment) {
        if (!"https".equals(scheme) || authority == null || path == null || query != null || fragment != null) return false;
        boolean support = host(authority, "support.claude.com") || host(authority, "support.anthropic.com");
        if (support && (path.isEmpty() || "/".equals(path))) return true;
        return (support || host(authority, "privacy.claude.com")) && ARTICLE.matcher(path).matches();
    }

    private static boolean host(String authority, String expected) {
        return expected.equalsIgnoreCase(authority) || (expected + ":443").equalsIgnoreCase(authority);
    }

    private static final class Hint {
        final Bundle headers;
        final String value;

        Hint(Bundle headers, String value) {
            this.headers = headers;
            this.value = value;
        }
    }
}
