import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.Signature;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.StandardOpenOption.CREATE_NEW;

/** Run with JDK 17, from the directory containing keystore.properties. See docs/RELEASING.md. */
public final class SignUpdate {
    private static final String PACKAGE = "com.adong.adchat";
    // SHA-256 of the DER signing certificate, not of its public key or a particular APK.
    private static final String CERTIFICATE = "3e4da1d062819d9f1065f85654de71ae5f0ad93aa10c52fc85faad0338a4e3b1";
    private static final String MANIFEST = "aster-update.json";
    private static final long MAX_BYTES = 200L * 1024 * 1024;
    private static final String STABLE = "v(?:0|[1-9][0-9]{0,8})(?:\\.(?:0|[1-9][0-9]{0,8})){2}";

    private record Release(int code, String name, int minSdk) {
        String apkName() { return "Aster-v" + name + ".apk"; }
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 2 || args.length > 4) {
            throw new IllegalArgumentException(
                "Usage: java tools/SignUpdate.java <signed.apk> <vX.Y.Z> [notes.txt] [output-directory]");
        }
        Path source = Path.of(args[0]);
        String tag = args[1];
        check(tag.matches(STABLE), "Expected a stable vX.Y.Z tag");
        Path notesPath = args.length > 2 ? Path.of(args[2]) : Path.of("release-notes", tag.substring(1) + ".txt");
        Path out = args.length > 3 ? Path.of(args[3]) : Path.of("ci-output");
        String notes = Files.readString(notesPath, UTF_8).replace("\r\n", "\n").strip();
        check(!notes.isBlank() && notes.length() <= 4000 && notes.matches("(?s).*\\p{IsHan}.*")
                && notes.chars().noneMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\t'),
            "Provide up to 4000 characters of Chinese plain-text release notes");

        check(Files.isRegularFile(source) && Files.size(source) > 0 && Files.size(source) <= MAX_BYTES,
            "Expected a nonempty APK of at most 200 MiB");
        Files.createDirectories(out);
        check(!Files.exists(out.resolve(MANIFEST)) && !Files.exists(out.resolve("Aster-" + tag + ".apk")),
            "Refusing to replace existing release assets. Choose a clean output directory");
        // Pin validation, hashing and publishing to the same snapshot even if another build starts.
        Path stage = Files.createTempDirectory(out, ".update-");
        Path apk = stage.resolve("release.apk");
        Path envelope = stage.resolve(MANIFEST);
        try {
            Files.copy(source, apk);
            long size = Files.size(apk);
            check(size > 0 && size <= MAX_BYTES, "Invalid APK length");
            verifyApk(apk);
            Release release = inspect(apk);
            check(tag.equals("v" + release.name), "Release tag does not match APK versionName");
            String hash = sha256(apk);
            String json = "{\"schema\":1,\"packageName\":\"" + PACKAGE
                + "\",\"versionCode\":" + release.code + ",\"versionName\":\"" + release.name
                + "\",\"minSdk\":" + release.minSdk + ",\"apkBytes\":" + size
                + ",\"apkSha256\":\"" + hash + "\",\"notes\":" + quote(notes) + "}";
            byte[] payload = json.getBytes(UTF_8);
            byte[] signature = sign(payload);
            Base64.Encoder encoder = Base64.getEncoder();
            Files.writeString(envelope, "{\"payload\":\"" + encoder.encodeToString(payload)
                + "\",\"signature\":\"" + encoder.encodeToString(signature) + "\"}", UTF_8, CREATE_NEW);
            Path target = Files.move(apk, out.resolve(release.apkName()));
            try {
                Files.move(envelope, out.resolve(MANIFEST));
            } catch (Exception failure) {
                Files.deleteIfExists(target);
                throw failure;
            }
            System.out.println(tag + " (code " + release.code + ", minSdk " + release.minSdk + "), "
                + size + " bytes, APK SHA-256 " + hash);
            System.out.println(target + "\n" + out.resolve(MANIFEST));
        } finally {
            Files.deleteIfExists(apk);
            Files.deleteIfExists(envelope);
            Files.deleteIfExists(stage);
        }
    }

    private static void verifyApk(Path apk) throws Exception {
        String report = runTool("apksigner", "verify", "--verbose", "--print-certs", apk.toString());
        check("1".equals(one(report, "^Number of signers: ([0-9]+)$")), "Expected one APK signer");
        String fingerprint = one(report, "^Signer #[0-9]+ certificate SHA-256 digest: ([0-9a-fA-F]{64})$");
        check(CERTIFICATE.equalsIgnoreCase(fingerprint), "APK signing certificate is not Aster's release certificate");
        check(Pattern.compile("(?m)^Verified using v(2|3) scheme .+: true$").matcher(report).find(),
            "Missing APK Signature Scheme v2/v3 verification");
    }

    private static Release inspect(Path apk) throws Exception {
        String badging = runTool("aapt2", "dump", "badging", apk.toString());
        String pkg = one(badging, "^package: (.+)$");
        check(PACKAGE.equals(one(pkg, "(?:^| )name='([^']+)'")) && !pkg.contains(" split="),
            "Expected the standalone official Aster package");
        String name = one(pkg, "(?:^| )versionName='([^']+)'");
        int code = Integer.parseInt(one(pkg, "(?:^| )versionCode='([0-9]+)'"));
        int sdk = Integer.parseInt(one(badging, "^(?:minSdkVersion|sdkVersion):'([0-9]+)'$"));
        check(("v" + name).matches(STABLE) && code > 0 && sdk > 0 && sdk <= 1000, "Invalid version or minimum SDK");
        String tree = runTool("aapt2", "dump", "xmltree", "--file", "AndroidManifest.xml", apk.toString());
        check(!badging.contains("application-debuggable")
                && !Pattern.compile("(?m)^\\s*A: .*:(?:debuggable|testOnly|versionCodeMajor)\\([^)]*\\)=(?!(?:false|0)$)")
                    .matcher(tree).find(), "Debug, test-only and extended versionCode APKs are not releases");
        return new Release(code, name, sdk);
    }

    private static byte[] sign(byte[] payload) throws Exception {
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(Path.of("keystore.properties"))) {
            p.load(in); // Same byte encoding and relative path convention as app/build.gradle.kts.
        }
        String alias = required(p, "keyAlias");
        Path storeFile = Path.of(required(p, "storeFile"));
        char[] storePass = required(p, "storePassword").toCharArray();
        char[] keyPass = required(p, "keyPassword").toCharArray();
        p.clear();
        try {
            KeyStore store = KeyStore.getInstance(storeFile.toFile(), storePass);
            check(store.isKeyEntry(alias), "Release signing alias is missing");
            var cert = store.getCertificate(alias);
            check(cert != null && CERTIFICATE.equals(HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(cert.getEncoded()))),
                "Key store certificate does not match the verified APK");
            PrivateKey key = (PrivateKey) store.getKey(alias, keyPass);
            String algorithm = switch (key.getAlgorithm()) {
                case "RSA" -> "SHA256withRSA";
                case "EC" -> "SHA256withECDSA";
                default -> throw new IllegalArgumentException("Expected an RSA or EC release key");
            };
            Signature signer = Signature.getInstance(algorithm);
            signer.initSign(key);
            signer.update(payload);
            byte[] signature = signer.sign();
            signer.initVerify(cert.getPublicKey());
            signer.update(payload);
            check(signer.verify(signature), "Update signature failed local verification");
            return signature;
        } finally {
            Arrays.fill(storePass, '\0');
            Arrays.fill(keyPass, '\0');
        }
    }

    private static String runTool(String tool, String... args) throws Exception {
        String home = System.getenv("ANDROID_HOME");
        if (home == null || home.isBlank()) home = System.getenv("ANDROID_SDK_ROOT");
        check(home != null && !home.isBlank(), "Set ANDROID_HOME to an Android SDK with Build Tools 36.0.0");
        Path binary = Path.of(home, "build-tools", "36.0.0", tool);
        check(Files.isExecutable(binary), "Android Build Tools 36.0.0 missing: " + tool);
        var command = new java.util.ArrayList<String>();
        command.add(binary.toString());
        command.addAll(Arrays.asList(args));
        ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true);
        builder.environment().keySet().removeIf(name -> name.startsWith("ASTER_") || name.equals("GH_TOKEN"));
        Process process = builder.start();
        String result;
        try (InputStream stream = process.getInputStream()) {
            result = new String(stream.readAllBytes(), UTF_8);
        }
        check(process.waitFor() == 0, tool + " failed. Check APK integrity and SDK installation");
        return result;
    }

    private static String one(String text, String pattern) {
        Matcher match = Pattern.compile(pattern, Pattern.MULTILINE).matcher(text);
        check(match.find(), "Required APK metadata missing: " + pattern);
        String value = match.group(1);
        check(!match.find(), "Ambiguous APK metadata: " + pattern);
        return value;
    }

    private static String sha256(Path path) throws Exception {
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        try (var stream = new DigestInputStream(Files.newInputStream(path), sha)) {
            stream.transferTo(OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(sha.digest());
    }

    private static String quote(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"")
            .replace("\n", "\\n").replace("\t", "\\t") + "\"";
    }

    private static String required(Properties props, String key) {
        String value = props.getProperty(key);
        check(value != null && !value.isEmpty(), "Missing property: " + key);
        return value;
    }

    private static void check(boolean condition, String error) {
        if (!condition) throw new IllegalArgumentException(error);
    }
}
