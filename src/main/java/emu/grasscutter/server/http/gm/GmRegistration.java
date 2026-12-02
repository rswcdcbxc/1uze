package emu.grasscutter.server.http.gm;

import static emu.grasscutter.config.Configuration.HTTP_INFO;

import emu.grasscutter.Grasscutter;
import emu.grasscutter.database.DatabaseHelper;
import emu.grasscutter.game.mail.Mail;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Self-service registration, proven by an in-game mail.
 *
 * <p>A web account is bound to one game UID, and the only way to prove the registrant owns that UID
 * is to make the server itself deliver a secret to that account's mailbox. The code never leaves
 * the game: it is mailed to the UID, typed back into the page, and thrown away.
 *
 * <p>Challenges live in memory (10 minutes, 5 attempts), so a restart simply voids pending
 * registrations rather than leaving mail codes valid forever.
 */
public final class GmRegistration {
    private static final Pattern USERNAME = Pattern.compile("^[A-Za-z0-9_]{3,24}$");
    private static final int MIN_PASSWORD = 8;
    private static final int CODE_TTL_SECONDS = 600;
    private static final int CODE_ATTEMPTS = 5;
    private static final int STARTS_PER_IP_PER_HOUR = 3;
    private static final SecureRandom RANDOM = new SecureRandom();

    private record Challenge(
            String id,
            String username,
            String passwordHash,
            int uid,
            String code,
            String ip,
            int attempts,
            long expiresAt) {}

    private record Pending(String challengeId, long expiresAt) {}

    private static final Map<String, Challenge> CHALLENGES = new ConcurrentHashMap<>();
    private static final Map<String, Pending> PENDING_BY_UID = new ConcurrentHashMap<>();

    private GmRegistration() {}

    /** A rejection that carries the HTTP status the route should answer with. */
    public static final class Rejected extends GmException {
        Rejected(int status, String message) {
            super(status, message);
        }
    }

    public record Started(String challengeId, int uid, int expiresInSeconds) {}

    /**
     * Validates the request, mails a code to {@code uid}, and returns the challenge to confirm.
     *
     * @throws Rejected with a user-facing reason
     */
    public static Started start(String username, String password, int uid, String ip) {
        if (username == null || !USERNAME.matcher(username.trim()).matches()) {
            throw new Rejected(400, "用户名需为 3–24 位字母、数字或下划线。");
        }
        if (password == null || password.length() < MIN_PASSWORD) {
            throw new Rejected(400, "密码至少 " + MIN_PASSWORD + " 位。");
        }
        if (password.length() > 128) {
            throw new Rejected(400, "密码过长。");
        }
        if (uid <= 0) {
            throw new Rejected(400, "请填写游戏内 UID。");
        }

        var name = username.trim();
        if (GmUserStore.find(name).isPresent()) {
            throw new Rejected(409, "该用户名已被注册。");
        }
        if (GmUserStore.uidTaken(uid)) {
            throw new Rejected(409, "该 UID 已绑定过网页账号，不能重复绑定。");
        }
        checkRateLimit(ip);

        var pending = PENDING_BY_UID.get(String.valueOf(uid));
        if (pending != null && pending.expiresAt() > System.currentTimeMillis()) {
            throw new Rejected(429, "该 UID 已有待确认的注册，请先在游戏中查收邮件。");
        }

        var player = playerOf(uid);
        if (player == null) {
            throw new Rejected(400, "服务器里没有这个 UID 的角色，请先在游戏内创建角色。");
        }

        var code = numericCode();
        var challenge =
                new Challenge(
                        UUID.randomUUID().toString().replace("-", ""),
                        name,
                        PasswordHash.hash(password),
                        uid,
                        code,
                        ip,
                        CODE_ATTEMPTS,
                        System.currentTimeMillis() + CODE_TTL_SECONDS * 1000L);

        CHALLENGES.put(challenge.id(), challenge);
        PENDING_BY_UID.put(String.valueOf(uid), new Pending(challenge.id(), challenge.expiresAt()));

        mailCode(player, code);
        Grasscutter.getLogger().info("面板: 已向 UID {} 发送注册验证码", uid);
        return new Started(challenge.id(), uid, CODE_TTL_SECONDS);
    }

    /**
     * Checks the mailed code and creates the account.
     *
     * @throws Rejected with a user-facing reason
     */
    public static GmUser confirm(String challengeId, String code) {
        if (challengeId == null || code == null || code.isBlank()) {
            throw new Rejected(400, "请填写邮件中的验证码。");
        }

        var challenge = CHALLENGES.get(challengeId);
        if (challenge == null) {
            throw new Rejected(400, "验证已失效，请重新发起注册。");
        }
        if (System.currentTimeMillis() > challenge.expiresAt()) {
            drop(challenge);
            throw new Rejected(400, "验证码已过期，请重新发起注册。");
        }
        if (challenge.attempts() <= 0) {
            drop(challenge);
            throw new Rejected(429, "验证码错误次数过多，请重新发起注册。");
        }

        if (!MessageDigest.isEqual(
                challenge.code().getBytes(StandardCharsets.UTF_8),
                code.trim().getBytes(StandardCharsets.UTF_8))) {
            CHALLENGES.put(
                    challenge.id(),
                    new Challenge(
                            challenge.id(), challenge.username(), challenge.passwordHash(),
                            challenge.uid(), challenge.code(), challenge.ip(),
                            challenge.attempts() - 1, challenge.expiresAt()));
            throw new Rejected(401, "验证码不正确。");
        }

        // Re-check now: another registration may have taken the name or the UID while this
        // challenge was waiting for its code.
        if (GmUserStore.find(challenge.username()).isPresent()) {
            drop(challenge);
            throw new Rejected(409, "该用户名已被注册。");
        }
        if (GmUserStore.uidTaken(challenge.uid())) {
            drop(challenge);
            throw new Rejected(409, "该 UID 已绑定过网页账号，不能重复绑定。");
        }

        var user = new GmUser();
        user.username = challenge.username();
        user.passwordHash = challenge.passwordHash();
        user.role = roleFor(challenge.uid()).name();
        user.uid = challenge.uid();
        user.enabled = true;
        user.createdAt = System.currentTimeMillis();
        user.createdBy = "register";
        user.lastLoginAt = System.currentTimeMillis();

        if (!GmUserStore.create(user)) {
            drop(challenge);
            throw new Rejected(409, "该用户名已被注册。");
        }

        drop(challenge);
        Grasscutter.getLogger()
                .info("面板: 新账号 {} 绑定 UID {}", user.username, user.uid);
        return user;
    }

    /**
     * Everybody who registers starts as an ordinary player. Only the built-in login holds every
     * permission, and config may name one UID to promote automatically.
     */
    private static GmRole roleFor(int uid) {
        var configuredOwner = HTTP_INFO.gm.ownerUid;
        return configuredOwner > 0 && configuredOwner == uid ? GmRole.OWNER : GmRole.PLAYER;
    }

    private static void drop(Challenge challenge) {
        CHALLENGES.remove(challenge.id());
        PENDING_BY_UID.remove(String.valueOf(challenge.uid()));
    }

    private static void checkRateLimit(String ip) {
        final var key = ip == null ? "?" : ip;
        final var now = System.currentTimeMillis();

        // compute() is atomic per key, so parallel requests from one address cannot race past the
        // limit by both reading the old count.
        var window =
                STARTS_BY_IP.compute(
                        key,
                        (ignored, current) -> {
                            if (current == null || now - current.windowStart() > 3_600_000L) {
                                return new RateWindow(now, 1);
                            }
                            return new RateWindow(current.windowStart(), current.count() + 1);
                        });

        if (window.count() > STARTS_PER_IP_PER_HOUR) {
            throw new Rejected(429, "注册请求过于频繁，请稍后再试。");
        }
    }

    private record RateWindow(long windowStart, int count) {}

    private static final Map<String, RateWindow> STARTS_BY_IP = new ConcurrentHashMap<>();

    private static emu.grasscutter.game.player.Player playerOf(int uid) {
        try {
            return DatabaseHelper.getPlayerByUid(uid);
        } catch (Exception exception) {
            Grasscutter.getLogger().warn("面板: 读取 UID {} 失败", uid, exception);
            return null;
        }
    }

    private static void mailCode(emu.grasscutter.game.player.Player player, String code) {
        var mail = new Mail();
        mail.mailContent.title = "账号绑定验证码";
        mail.mailContent.content =
                "你的验证码是 " + code + "，10 分钟内有效。\n"
                        + "把它填到网页的注册页面即可绑定 UID " + player.getUid() + "。\n"
                        + "如非本人操作，请忽略这封邮件。";
        mail.mailContent.sender = "AstaPS";
        player.sendMail(mail);
    }

    private static String numericCode() {
        return String.format("%06d", RANDOM.nextInt(1_000_000));
    }
}
