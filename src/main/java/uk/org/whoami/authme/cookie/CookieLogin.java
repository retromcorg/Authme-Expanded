package uk.org.whoami.authme.cookie;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.retromc.evolutions.bukkit.EvolutionsAPI;
import org.retromc.evolutions.bukkit.cookies.CookieScope;
import org.retromc.evolutions.bukkit.cookies.CookieState;
import uk.org.whoami.authme.ConsoleLogger;
import uk.org.whoami.authme.settings.Settings;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.util.function.Consumer;

public final class CookieLogin {

    public static final String KEY = "authme.session";
    public static final String ECC_PLUGIN_NAME = "ECC-2";

    private static final Charset UTF8 = Charset.forName("UTF-8");

    private final Settings settings = Settings.getInstance();

    private boolean resolved;
    private EvolutionsAPI api;

    public boolean isAvailable() {
        return settings.isCookieLoginEnabled() && resolve();
    }

    private boolean resolve() {
        if (api != null) {
            return true;
        }
        if (resolved) {
            return false;
        }
        resolved = true;
        if (Bukkit.getServer().getPluginManager().getPlugin(ECC_PLUGIN_NAME) == null) {
            ConsoleLogger.info("Cookie login is enabled but ECC-2 is not installed. Cookie login is off.");
            return false;
        }
        try {
            api = Bukkit.getServer().getServicesManager().load(EvolutionsAPI.class);
        } catch (Throwable t) {
            ConsoleLogger.info("Cookie login is enabled but this ECC-2 version has no cookie support (" + t + "). Cookie login is off.");
            return false;
        }
        if (api == null) {
            ConsoleLogger.info("Cookie login is enabled but ECC-2 has no EvolutionsAPI service. Cookie login is off.");
            return false;
        }
        ConsoleLogger.info("Cookie login enabled (" + settings.getCookieLoginState() + " cookies, " + settings.getCookieLoginScope() + " scope).");
        return true;
    }

    public void issue(Player player, String name, String hash, String ip) {
        if (!isAvailable()) {
            return;
        }
        long expiresAt = System.currentTimeMillis() + settings.getCookieLoginTimeout() * 60000L;
        store(player, sign(name, expiresAt, hash, ip), expiresAt);
    }

    public void reissue(Player player, String token, long expiresAt) {
        if (isAvailable()) {
            store(player, token, expiresAt);
        }
    }

    public void clear(Player player) {
        if (isAvailable()) {
            api.deleteCookie(player, KEY, scope(), null);
        }
    }

    public boolean request(Player player, Consumer<String> callback) {
        return isAvailable() && api.requestCookie(player, KEY, callback);
    }

    public long verify(String token, String name, String hash, String ip) {
        if (token == null) {
            return 0;
        }
        int dot = token.indexOf('.');
        if (dot < 1 || dot == token.length() - 1) {
            return 0;
        }
        long expiresAt;
        try {
            expiresAt = Long.parseLong(token.substring(0, dot));
        } catch (NumberFormatException e) {
            return 0;
        }
        if (expiresAt <= System.currentTimeMillis()) {
            return 0;
        }
        String expected = sign(name, expiresAt, hash, ip);
        boolean ok = MessageDigest.isEqual(expected.getBytes(UTF8), token.getBytes(UTF8));
        return ok ? expiresAt : 0;
    }

    private void store(Player player, String token, long expiresAt) {
        api.setCookie(player, KEY, token, scope(), state(), null, Long.valueOf(expiresAt));
    }

    private CookieScope scope() {
        try {
            return CookieScope.valueOf(settings.getCookieLoginScope());
        } catch (IllegalArgumentException e) {
            ConsoleLogger.info("Unknown cookielogin.scope \"" + settings.getCookieLoginScope() + "\" in config.yml, using DOMAIN.");
            return CookieScope.DOMAIN;
        }
    }

    private CookieState state() {
        try {
            return CookieState.valueOf(settings.getCookieLoginState());
        } catch (IllegalArgumentException e) {
            ConsoleLogger.info("Unknown cookielogin.state \"" + settings.getCookieLoginState() + "\" in config.yml, using TRANSFER.");
            return CookieState.TRANSFER;
        }
    }

    private String sign(String name, long expiresAt, String hash, String ip) {
        String data = "authme-cookie-v1|" + name + "|" + expiresAt + "|" + (settings.isCookieLoginBoundToIp() ? ip : "") + "|" + hash;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(settings.getCookieLoginSecret().getBytes(UTF8), "HmacSHA256"));
            byte[] out = mac.doFinal(data.getBytes(UTF8));
            StringBuilder sb = new StringBuilder(expiresAt + ".");
            for (byte b : out) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("HmacSHA256 unavailable", e);
        }
    }
}
