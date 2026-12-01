import java.rmi.Naming;
import java.rmi.RemoteException;
import java.util.*;
import java.util.concurrent.*;

public class RmiChecks {
    interface Request { void send() throws Exception; }
    static void check(boolean result, String message) {
        if (!result) throw new AssertionError(message);
    }
    static void rejects(Request request, String message) throws Exception {
        try {
            request.send();
        } catch (RemoteException error) {
            check(error.getMessage().contains(message), error.toString());
            return;
        }
        throw new AssertionError("Expected rejection: " + message);
    }
    static void is(String actual, String expected) {
        check(expected.equals(actual), "Expected " + expected + ", got " + actual);
    }
    static boolean has(List<Course> courses, String id) {
        return courses.stream().anyMatch(c -> c.getCourseNum().equals(id));
    }
    static void passed(String ids) { System.out.println(ids + " PASS"); }

    static String password(String variable, String prompt) {
        String value = System.getenv(variable);
        if (value != null) return value;
        if (System.console() == null) throw new IllegalStateException("Use an interactive terminal.");
        char[] chars = System.console().readPassword("%s", prompt);
        if (chars == null) throw new IllegalStateException("No password supplied.");
        try {
            return new String(chars);
        } finally {
            Arrays.fill(chars, '\0');
        }
    }

    static void checkSignup(ServerIF server, boolean afterRestart) throws Exception {
        String id = "20100124";
        String password = password("TEST_SIGNUP_PASSWORD", "Signup test password (12 or more characters): ");
        if (!afterRestart) {
            is(server.registerStudentAccount("missing-student", password, null), "Student not found.");
            is(server.registerStudentAccount("testadmin", password, null), "Student not found.");
            is(server.registerStudentAccount("testadmin", password, "Test Admin CS"),
                    "An account already exists for this student.");
            is(server.registerStudentAccount(id, "short", null), "Use at least 12 characters.");
            DataIF data = (DataIF) Naming.lookup("Data");
            rejects(() -> data.registerStudentAccount(null, id, password, null), "Data access denied.");

            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                Future<String> first = pool.submit(() -> server.registerStudentAccount(id, password, null));
                Future<String> second = pool.submit(() -> server.registerStudentAccount(id, password, null));
                check(new HashSet<>(Arrays.asList(first.get(), second.get())).equals(new HashSet<>(Arrays.asList(
                        "Student account created. Choose Login to sign in.",
                        "An account already exists for this student."))), "Concurrent or duplicate signup");
            } finally {
                pool.shutdownNow();
            }
        }
        is(server.registerStudentAccount(id, password + "different", null), "An account already exists for this student.");
        check(server.login(id, password + "different") == null, "Duplicate signup changed the password");
        String token = server.login(id, password);
        check(token != null && !server.isAdmin(token), "New account should be an authenticated student");
        server.logout(token);
        passed(afterRestart ? "Signup persists after restart" : "Signup, duplicate rejection and immediate login");
    }

    public static void main(String[] args) throws Exception {
        ServerIF server = (ServerIF) Naming.lookup("Server");
        String mode = args[0];
        if (mode.equals("signup") || mode.equals("signup-restarted")) {
            checkSignup(server, mode.equals("signup-restarted"));
            return;
        }
        String student = "20100123";
        String pass = password("TEST_STUDENT_PASSWORD", "Student password: ");
        String studentToken = server.login(student, pass);
        check(studentToken != null && studentToken.length() == 43, "Student login");
        if (mode.equals("expiry")) {
            Thread.sleep(1250);
            rejects(() -> server.getAllCourseData(studentToken), "Session expired");
            passed("T03 expiry");
            return;
        }
        String admin = server.login("testadmin", password("TEST_ADMIN_PASSWORD", "Test admin password: "));
        check(admin != null && server.isAdmin(admin) && !server.isAdmin(studentToken), "Roles");
        if (mode.equals("restarted")) {
            check(has(server.getRegisteredCourses(studentToken, student), "17654"), "Registration missing");
            check(server.getStudent(admin, "demo") != null, "Student add not persisted");
            check(has(server.getAllCourseData(admin), "demo101"), "Course add not persisted");
            passed("T06 and T08/T09 add persistence");
            is(server.cancelCourse(studentToken, student, "17654"), "Course cancellation completed.");
            is(server.deleteStudent(admin, "demo"), "Student deleted.");
            is(server.deleteCourse(admin, "demo102"), "Course deleted.");
            is(server.deleteCourse(admin, "demo101"), "Course deleted.");
            return;
        }
        if (mode.equals("cancelled")) {
            check(server.getRegisteredCourses(studentToken, student).isEmpty(), "Cancellation missing");
            check(server.getStudent(admin, "demo") == null, "Student deletion not persisted");
            check(!has(server.getAllCourseData(admin), "demo101"), "Course deletion not persisted");
            passed("T07 and T08/T09 delete persistence");
            return;
        }
        if (mode.equals("failure")) {
            rejects(() -> server.registerCourse(studentToken, student, "17654"), "Could not save Registrations.txt");
            check(server.getRegisteredCourses(studentToken, student).isEmpty(), "In-memory mutation after failure");
            passed("Storage failure leaves in-memory state unchanged");
            return;
        }
        check(!server.getAllCourseData(studentToken).isEmpty(), "Catalog unavailable");
        passed("T01");
        check(server.login(student, pass + "incorrect") == null, "Wrong password was accepted");
        passed("T02");
        rejects(() -> server.getAllCourseData(null), "Authentication required");
        rejects(() -> server.getAllCourseData("f".repeat(43)), "Authentication required");
        passed("T03 missing/forged");
        String signedOut = server.login(student, pass);
        server.logout(signedOut);
        rejects(() -> server.getAllCourseData(signedOut), "Authentication required");
        passed("T04");
        rejects(() -> server.addStudent(studentToken, "denied Test Student CS"), "Administrator permission required");
        rejects(() -> server.deleteStudent(studentToken, "20090421"), "Administrator permission required");
        rejects(() -> server.addCourse(studentToken, "denied Test Course MON 9 10"), "Administrator permission required");
        rejects(() -> server.deleteCourse(studentToken, "17655"), "Administrator permission required");
        check(!server.getAllStudentData(studentToken).isEmpty(), "Students can list students");
        server.getRegisteredStudents(studentToken, "17654"); // Students can list registered students.
        passed("T05");
        is(server.addStudent(admin, "demo Test Student CS"), "Student added.");
        is(server.addCourse(admin, "demo101 Test Intro MON 9 10"), "Course added.");
        is(server.addCourse(admin, "demo102 Test Advanced MON 10 11 demo101"), "Course added.");
        check(server.getStudent(admin, "demo") != null, "Added student missing");
        check(has(server.getAllCourseData(admin), "demo101"), "Added course missing");
        passed("T08/T09");
        is(server.addStudent(admin, "demo Test Student CS"), "Duplicate student ID.");
        is(server.addCourse(admin, "demo101 Test Intro MON 9 10"), "Duplicate course ID.");
        is(server.deleteStudent(admin, "missing"), "Student not found.");
        is(server.deleteCourse(admin, "missing"), "Course not found.");
        is(server.addStudent(admin, "incomplete"), "Invalid student record.");
        is(server.addCourse(admin, "broken Test Invalid MON 11 10"), "Invalid course schedule.");
        is(server.addCourse(admin, "broken Test Invalid MON 10 11 unknown"), "Invalid prerequisite IDs.");
        passed("T10");
        is(server.registerCourse(admin, "demo", "demo101"), "Registration completed.");
        is(server.registerCourse(admin, "demo", "demo102"), "Missing completed prerequisite: demo101");
        passed("T11");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<String> first = pool.submit(() -> server.registerCourse(studentToken, student, "17654"));
            Future<String> second = pool.submit(() -> server.registerCourse(studentToken, student, "17654"));
            check(new HashSet<>(Arrays.asList(first.get(), second.get()))
                    .equals(new HashSet<>(Arrays.asList("Registration completed.", "Already registered."))),
                    "Concurrent duplicate registration");
        } finally {
            pool.shutdownNow();
        }
        passed("T12 and concurrent duplicate");
        is(server.registerCourse(studentToken, student, "17653"), "Schedule conflict.");
        is(server.registerCourse(studentToken, student, "12345"), "Course already completed.");
        check(has(server.getCompletedCourseData(studentToken, student), "12345"), "Completed course lookup");
        check(server.getRegisteredStudents(admin, "17654").size() == 1, "Registered student lookup");
        passed("T13");
        is(server.deleteStudent(admin, "demo"), "Student has registrations or an account.");
        is(server.deleteCourse(admin, "17654"), "Course is referenced by registrations, completions, or prerequisites.");
        is(server.deleteCourse(admin, "17651"), "Course is referenced by registrations, completions, or prerequisites.");
        is(server.cancelCourse(admin, "demo", "demo101"), "Course cancellation completed.");
        is(server.deleteCourse(admin, "demo101"), "Course is referenced by registrations, completions, or prerequisites.");
        passed("T14");
        for (Request request : Arrays.<Request>asList(
                () -> server.getStudent(studentToken, "demo"),
                () -> server.getRegisteredCourses(studentToken, "demo"),
                () -> server.getCompletedCourseData(studentToken, "demo"),
                () -> server.registerCourse(studentToken, "demo", "demo101"),
                () -> server.cancelCourse(studentToken, "demo", "demo101"))) {
            rejects(request, "Access to another student denied");
        }
        passed("T16");
        DataIF data = (DataIF) Naming.lookup("Data");
        for (Request request : Arrays.<Request>asList(
                () -> data.getAllStudentData(null),
                () -> data.getAllCourseData(null),
                () -> data.getStudent(null, student),
                () -> data.getCompletedCourseData(null, student),
                () -> data.getRegisteredCourses(null, student),
                () -> data.registerCourse(studentToken, student, "17653"),
                () -> data.getRegisteredStudents(null, "17654"),
                () -> data.authenticate(null, student, pass),
                () -> data.cancelCourse(null, student, "17654"),
                () -> data.addStudent(null, "denied Test Student CS"),
                () -> data.deleteStudent(null, student),
                () -> data.addCourse(null, "denied Test Course MON 9 10"),
                () -> data.deleteCourse("f".repeat(44), "17654"))) {
            rejects(request, "Data access denied");
        }
        passed("T17 every Data method");
    }
}
