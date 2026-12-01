import java.io.Console;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

public class AccountList {
    private static final int ITERATIONS = 600_000;
    private static final SecureRandom RANDOM = new SecureRandom();
    private final Path file;
    private final Map<String, String[]> accounts = new LinkedHashMap<>();

    public AccountList(Path file) throws IOException {
        this.file = file;
        for (String line : Files.readAllLines(file)) {
            if (line.trim().isEmpty()) continue;
            String[] row = line.trim().split("\\s+");
            if (!isHashed(row) || accounts.putIfAbsent(row[0], row) != null) {
                throw new IOException("Invalid account file. Run AccountList migrate for legacy credentials.");
            }
        }
    }

    private static boolean isHashed(String[] row) {
        if (row.length != 4 || !("ADMIN".equals(row[1]) || "STUDENT".equals(row[1]))) {
            return false;
        }
        try {
            return Base64.getDecoder().decode(row[2]).length == 16
                    && Base64.getDecoder().decode(row[3]).length == 32;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    public boolean contains(String id) {
        return accounts.containsKey(id);
    }

    public String authenticate(String id, String password) {
        String[] row = accounts.get(id);
        if (row == null || password == null) return null;
        char[] chars = password.toCharArray();
        try {
            byte[] actual = derive(chars, Base64.getDecoder().decode(row[2]));
            return MessageDigest.isEqual(Base64.getDecoder().decode(row[3]), actual) ? row[1] : null;
        } finally {
            Arrays.fill(chars, '\0');
        }
    }

    private static byte[] derive(char[] password, byte[] salt) {
        PBEKeySpec spec = new PBEKeySpec(password, salt, ITERATIONS, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("PBKDF2WithHmacSHA256 is unavailable.", e);
        } finally {
            spec.clearPassword();
        }
    }

    private static String hash(String id, String role, char[] password) {
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        Base64.Encoder encoder = Base64.getEncoder();
        return id + " " + role + " " + encoder.encodeToString(salt) + " "
                + encoder.encodeToString(derive(password, salt));
    }

    // Data calls this while holding its monitor, and offline commands hold the data directory lock.
    void savePassword(String id, String role, char[] password) throws IOException {
        String updatedRow = hash(id, role, password);
        List<String> rows = new ArrayList<>();
        boolean existing = false;
        for (String[] row : accounts.values()) {
            if (row[0].equals(id)) {
                rows.add(updatedRow);
                existing = true;
            } else {
                rows.add(String.join(" ", row));
            }
        }
        if (!existing) rows.add(updatedRow);
        TextStore.replace(file, rows);
        accounts.put(id, updatedRow.split(" "));
    }

    // Run offline against the actual data directory before starting Data.
    public static void main(String[] args) throws IOException {
        if (args.length == 1 && "key".equals(args[0])) {
            byte[] key = new byte[32];
            RANDOM.nextBytes(key);
            System.out.println(Base64.getEncoder().encodeToString(key));
            return;
        }
        boolean migrate = args.length == 2 && "migrate".equals(args[0]);
        boolean reset = args.length == 3 && "reset".equals(args[0]);
        boolean add = args.length == 4 && "add".equals(args[0])
                && ("ADMIN".equals(args[3]) || "STUDENT".equals(args[3]));
        if (!migrate && !reset && !add) {
            System.out.println("Usage: AccountList key | migrate <file> | add <file> <id> <ADMIN|STUDENT> | reset <file> <id>");
            return;
        }
        Path file = Paths.get(args[1]).toRealPath();
        Path lockFile = file.getParent().resolve(".data.lock");
        try (FileChannel channel = FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             FileLock lock = channel.tryLock()) {
            if (lock == null) throw new IOException("Stop Data before changing the account file.");
            if (migrate) {
                migrate(file);
            } else {
                updatePassword(file, args[2], reset ? null : args[3]);
            }
        }
    }

    private static void migrate(Path file) throws IOException {
        List<String> migrated = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (String line : Files.readAllLines(file)) {
            if (line.trim().isEmpty()) continue;
            String[] row = line.trim().split("\\s+");
            if (!ids.add(row[0])) throw new IOException("Duplicate account ID.");
            if (isHashed(row)) {
                migrated.add(line);
            } else if (row.length == 2) {
                char[] password = row[1].toCharArray();
                try {
                    migrated.add(hash(row[0], "STUDENT", password));
                } finally {
                    Arrays.fill(password, '\0');
                }
            } else {
                throw new IOException("Invalid legacy account row.");
            }
        }
        TextStore.replace(file, migrated);
        System.out.println("Account migration completed.");
    }

    private static void updatePassword(Path file, String id, String newRole) throws IOException {
        AccountList store = new AccountList(file);
        boolean reset = newRole == null;
        if (reset && !store.contains(id)) throw new IOException("Account not found.");
        if (!reset && (!id.matches("[A-Za-z0-9_-]+") || store.contains(id))) {
            throw new IOException("Invalid or duplicate account ID.");
        }
        Console console = System.console();
        if (console == null) throw new IOException("Run account provisioning in an interactive terminal.");
        char[] password = console.readPassword("New password: ");
        if (password == null) throw new IOException("No password supplied.");
        char[] confirmation = null;
        try {
            if (password.length < 12) throw new IOException("Use at least 12 characters.");
            confirmation = console.readPassword("Confirm password: ");
            if (!Arrays.equals(password, confirmation)) throw new IOException("Passwords do not match.");
            String role = reset ? store.accounts.get(id)[1] : newRole;
            store.savePassword(id, role, password);
            System.out.println(reset ? "Password reset completed." : "Account created.");
        } finally {
            Arrays.fill(password, '\0');
            if (confirmation != null) Arrays.fill(confirmation, '\0');
        }
    }
}
