package io.github.brunocorreiadev.docgen.backend.files;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Files that usually hold credentials or private keys (EP05-T03). They are never read, whatever the
 * project settings say. The list is documented in the backend README; it is a safety net, and the
 * user still sees every file that is sent.
 */
public final class SensitiveFiles {

  private static final Set<String> NAMES =
      Set.of(
          ".env",
          ".envrc",
          ".netrc",
          "_netrc",
          ".npmrc",
          ".pypirc",
          ".pgpass",
          ".htpasswd",
          ".git-credentials",
          ".dockercfg",
          "credentials",
          "credentials.json",
          "credentials.xml",
          "client_secret.json",
          "service-account.json",
          "secrets.yml",
          "secrets.yaml",
          "secrets.json",
          "secrets.toml",
          "id_rsa",
          "id_dsa",
          "id_ecdsa",
          "id_ed25519",
          "known_hosts",
          "authorized_keys",
          "terraform.tfstate",
          "terraform.tfstate.backup",
          "settings-security.xml");

  private static final Set<String> EXTENSIONS =
      Set.of(
          "pem",
          "key",
          "p8",
          "p12",
          "pfx",
          "jks",
          "keystore",
          "truststore",
          "ppk",
          "asc",
          "gpg",
          "pgp",
          "kdbx",
          "tfvars",
          "ovpn",
          "der",
          "crt",
          "cer",
          "csr");

  private static final List<Pattern> PATTERNS =
      List.of(
          Pattern.compile("\\.env\\..+"),
          Pattern.compile("id_(rsa|dsa|ecdsa|ed25519)(_[a-z0-9]+)?(\\.pub)?"),
          Pattern.compile(".*\\.secrets?\\..+"),
          Pattern.compile(".+\\.tfstate(\\..+)?"));

  /** Directories whose whole content is credentials, wherever they appear in the repository. */
  private static final Set<String> DIRECTORIES = Set.of(".ssh", ".gnupg", ".aws", ".azure");

  private SensitiveFiles() {}

  /**
   * Whether the file at {@code relativePath} must never be read.
   *
   * @param relativePath path relative to the project root, with {@code /} as separator
   */
  public static boolean isSensitive(String relativePath) {
    String[] segments = relativePath.split("/");
    for (int i = 0; i < segments.length - 1; i++) {
      if (DIRECTORIES.contains(segments[i].toLowerCase(Locale.ROOT))) {
        return true;
      }
    }
    String name = segments[segments.length - 1].toLowerCase(Locale.ROOT);
    if (name.equals(".env.example") || name.equals(".env.sample") || name.equals(".env.template")) {
      return false;
    }
    if (NAMES.contains(name)) {
      return true;
    }
    int dot = name.lastIndexOf('.');
    if (dot > 0 && EXTENSIONS.contains(name.substring(dot + 1))) {
      return true;
    }
    return PATTERNS.stream().anyMatch(pattern -> pattern.matcher(name).matches());
  }

  /** Whether a directory with this name is skipped as a whole. */
  public static boolean isSensitiveDirectory(String name) {
    return DIRECTORIES.contains(name.toLowerCase(Locale.ROOT));
  }
}
