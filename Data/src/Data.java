import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.rmi.Naming;
import java.rmi.RemoteException;
import java.rmi.server.UnicastRemoteObject;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;

public class Data implements DataIF {
    private final Path directory;
    private final byte[] serverKey;
    private final AccountList accounts;
    private final StudentList students;
    private final CourseList courses;
    private final Map<String, Set<String>> registrations = new LinkedHashMap<>();

    private Data(Path directory, byte[] serverKey) throws IOException {
        this.directory = directory;
        this.serverKey = serverKey;
        accounts = new AccountList(directory.resolve("Accounts.txt"));
        students = new StudentList(directory.resolve("Students.txt").toString());
        courses = new CourseList(directory.resolve("Courses.txt").toString());
        Path file = directory.resolve("Registrations.txt");
        if (Files.notExists(file)) return;
        for (String line : Files.readAllLines(file)) {
            if (line.trim().isEmpty()) continue;
            String[] row = line.trim().split("\\s+");
            if (row.length != 2 || students.getStudent(row[0]) == null || courses.getCourse(row[1]) == null
                    || !registrations.computeIfAbsent(row[0], id -> new LinkedHashSet<>()).add(row[1])) {
                throw new IOException("Invalid or duplicate record in Registrations.txt.");
            }
        }
    }

    public static void main(String[] args) throws Exception {
        String key = System.getenv("RMI_DATA_KEY");
        if (key == null || Base64.getDecoder().decode(key).length != 32) {
            throw new IllegalStateException("Set RMI_DATA_KEY using AccountList key.");
        }
        Path directory = Paths.get("../data");
        try (FileChannel channel = FileChannel.open(directory.resolve(".data.lock"),
                    StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             FileLock lock = channel.tryLock()) {
            if (lock == null) throw new IOException("The data directory is already in use.");
            Data data = new Data(directory, key.getBytes(StandardCharsets.UTF_8));
            DataIF stub = (DataIF) UnicastRemoteObject.exportObject(data, 0);
            try {
                Naming.rebind("Data", stub);
                System.out.println("Data is ready !!!");
                new CountDownLatch(1).await();
            } finally {
                UnicastRemoteObject.unexportObject(data, true);
            }
        }
    }

    private void requireServer(String key) throws RemoteException {
        if (key == null || key.length() != 44
                || !MessageDigest.isEqual(serverKey, key.getBytes(StandardCharsets.UTF_8))) {
            throw new RemoteException("Data access denied.");
        }
    }

    @Override
    public synchronized String registerStudentAccount(String key, String studentId, String password,
            String studentInfo) throws RemoteException {
        requireServer(key);
        if (studentId == null || !validId(studentId)) {
            return studentInfo == null ? "Student not found." : "Invalid student ID.";
        }
        if (password == null || password.length() < 12) return "Use at least 12 characters.";
        Student student = students.getStudent(studentId);
        // The Client asks for student information only after this reply.
        if (student == null && studentInfo == null) return "Student not found.";
        if (accounts.contains(studentId)) return "An account already exists for this student.";

        // New student: save the student record first, then the account. If the account save fails,
        // the record is rolled back, so a half-finished signup never leaves an account without a student.
        List<String> previousStudents = null;
        if (student == null) {
            String record = studentId + " " + studentInfo.trim();
            if (invalidRecord(record, 4) || record.split("\\s+").length != 4) {
                return "Invalid student information.";
            }
            student = new Student(record);
            previousStudents = studentRows(null);
            List<String> rows = new ArrayList<>(previousStudents);
            rows.add(student.toString());
            save("Students.txt", rows);
        }
        char[] chars = password.toCharArray();
        try {
            accounts.savePassword(studentId, "STUDENT", chars);
        } catch (IOException e) {
            if (previousStudents != null) {
                try {
                    save("Students.txt", previousStudents);
                } catch (RemoteException rollbackFailed) {
                    // The file still holds the record; keep memory in step. Retrying signup creates the account only.
                    students.getAllStudentRecords().add(student);
                }
            }
            throw new RemoteException("Could not save the student account.");
        } finally {
            Arrays.fill(chars, '\0');
        }
        if (previousStudents != null) students.getAllStudentRecords().add(student);
        return "Student account created. Choose Login to sign in.";
    }

    @Override
    public synchronized String authenticate(String key, String id, String password) throws RemoteException {
        requireServer(key);
        String role = accounts.authenticate(id, password);
        return "STUDENT".equals(role) && students.getStudent(id) == null ? null : role;
    }

    @Override
    public synchronized ArrayList<Student> getAllStudentData(String key) throws RemoteException {
        requireServer(key);
        return new ArrayList<>(students.getAllStudentRecords());
    }

    @Override
    public synchronized ArrayList<Course> getAllCourseData(String key) throws RemoteException {
        requireServer(key);
        return new ArrayList<>(courses.getAllCourseRecords());
    }

    @Override
    public synchronized Student getStudent(String key, String id) throws RemoteException {
        requireServer(key);
        return students.getStudent(id);
    }

    @Override
    public synchronized ArrayList<Course> getCompletedCourseData(String key, String id) throws RemoteException {
        requireServer(key);
        Student student = students.getStudent(id);
        ArrayList<Course> result = new ArrayList<>();
        if (student != null) {
            for (String courseId : student.getCompletedCourses()) {
                Course course = courses.getCourse(courseId);
                if (course != null) result.add(course);
            }
        }
        return result;
    }

    @Override
    public synchronized ArrayList<Course> getRegisteredCourses(String key, String id) throws RemoteException {
        requireServer(key);
        ArrayList<Course> result = new ArrayList<>();
        Set<String> ids = registrations.get(id);
        if (ids != null) {
            for (String courseId : ids) result.add(courses.getCourse(courseId));
        }
        return result;
    }

    @Override
    public synchronized ArrayList<Student> getRegisteredStudents(String key, String courseId) throws RemoteException {
        requireServer(key);
        ArrayList<Student> result = new ArrayList<>();
        for (Map.Entry<String, Set<String>> row : registrations.entrySet()) {
            if (row.getValue().contains(courseId)) result.add(students.getStudent(row.getKey()));
        }
        return result;
    }

    @Override
    public synchronized String registerCourse(String key, String studentId, String courseId) throws RemoteException {
        requireServer(key);
        Student student = students.getStudent(studentId);
        Course course = courses.getCourse(courseId);
        if (student == null) return "Student not found.";
        if (course == null) return "Course not found.";
        if (student.getCompletedCourses().contains(courseId)) return "Course already completed.";
        Set<String> registered = registrations.get(studentId);
        if (registered != null && registered.contains(courseId)) return "Already registered.";
        for (String prerequisite : course.getPreCourses()) {
            if (!student.getCompletedCourses().contains(prerequisite)) {
                return "Missing completed prerequisite: " + prerequisite;
            }
        }
        if (registered != null) {
            for (String id : registered) {
                Course existing = courses.getCourse(id);
                if (existing.getDay().equals(course.getDay())
                        && course.getStartTime() < existing.getEndTime()
                        && course.getEndTime() > existing.getStartTime()) {
                    return "Schedule conflict.";
                }
            }
        }
        saveRegistration(studentId, courseId, true);
        return "Registration completed.";
    }

    @Override
    public synchronized String cancelCourse(String key, String studentId, String courseId) throws RemoteException {
        requireServer(key);
        if (students.getStudent(studentId) == null) return "Student not found.";
        Set<String> registered = registrations.get(studentId);
        if (registered == null || !registered.contains(courseId)) return "Course not registered.";
        saveRegistration(studentId, courseId, false);
        return "Course cancellation completed.";
    }

    private void saveRegistration(String studentId, String courseId, boolean add) throws RemoteException {
        List<String> rows = new ArrayList<>();
        for (Map.Entry<String, Set<String>> row : registrations.entrySet()) {
            for (String id : row.getValue()) {
                if (add || !row.getKey().equals(studentId) || !id.equals(courseId)) {
                    rows.add(row.getKey() + " " + id);
                }
            }
        }
        if (add) rows.add(studentId + " " + courseId);
        save("Registrations.txt", rows);
        if (add) {
            registrations.computeIfAbsent(studentId, id -> new LinkedHashSet<>()).add(courseId);
        } else {
            Set<String> ids = registrations.get(studentId);
            ids.remove(courseId);
            if (ids.isEmpty()) registrations.remove(studentId);
        }
    }

    @Override
    public synchronized String addStudent(String key, String record) throws RemoteException {
        requireServer(key);
        if (invalidRecord(record, 4)) return "Invalid student record.";
        Student student = new Student(record);
        if (!validId(student.getStudentId())) return "Invalid student ID.";
        if (students.getStudent(student.getStudentId()) != null) return "Duplicate student ID.";
        if (!validCourseReferences(student.getCompletedCourses(), null)) return "Invalid completed course IDs.";
        List<String> rows = studentRows(null);
        rows.add(student.toString());
        save("Students.txt", rows);
        students.getAllStudentRecords().add(student);
        return "Student added.";
    }

    @Override
    public synchronized String deleteStudent(String key, String id) throws RemoteException {
        requireServer(key);
        Student student = students.getStudent(id);
        if (student == null) return "Student not found.";
        if (registrations.containsKey(id) || accounts.contains(id)) {
            return "Student has registrations or an account.";
        }
        save("Students.txt", studentRows(id));
        students.getAllStudentRecords().remove(student);
        return "Student deleted.";
    }

    @Override
    public synchronized String addCourse(String key, String record) throws RemoteException {
        requireServer(key);
        if (invalidRecord(record, 6)) return "Invalid course record.";
        Course course;
        try {
            course = new Course(record);
        } catch (NumberFormatException e) {
            return "Invalid course hours.";
        }
        if (!validId(course.getCourseNum())) return "Invalid course ID.";
        if (courses.getCourse(course.getCourseNum()) != null) return "Duplicate course ID.";
        if (!course.getDay().matches("MON|TUE|WED|THU|FRI|SAT|SUN")
                || course.getStartTime() < 0 || course.getEndTime() > 24
                || course.getStartTime() >= course.getEndTime()) return "Invalid course schedule.";
        if (!validCourseReferences(course.getPreCourses(), course.getCourseNum())) return "Invalid prerequisite IDs.";
        List<String> rows = courseRows(null);
        rows.add(course.toRecord());
        save("Courses.txt", rows);
        courses.getAllCourseRecords().add(course);
        return "Course added.";
    }

    @Override
    public synchronized String deleteCourse(String key, String id) throws RemoteException {
        requireServer(key);
        Course course = courses.getCourse(id);
        if (course == null) return "Course not found.";
        if (registrations.values().stream().anyMatch(ids -> ids.contains(id))
                || students.getAllStudentRecords().stream().anyMatch(student -> student.getCompletedCourses().contains(id))
                || courses.getAllCourseRecords().stream().anyMatch(other -> other.getPreCourses().contains(id))) {
            return "Course is referenced by registrations, completions, or prerequisites.";
        }
        save("Courses.txt", courseRows(id));
        courses.getAllCourseRecords().remove(course);
        return "Course deleted.";
    }

    private static boolean invalidRecord(String record, int fields) {
        return record == null || record.chars().anyMatch(character -> character != '\t' && Character.isISOControl(character))
                || record.trim().split("\\s+").length < fields;
    }

    private static boolean validId(String id) {
        return id.matches("[A-Za-z0-9_-]+");
    }

    private boolean validCourseReferences(List<String> ids, String ownId) {
        Set<String> seen = new LinkedHashSet<>();
        for (String id : ids) {
            if (id.equals(ownId) || courses.getCourse(id) == null || !seen.add(id)) return false;
        }
        return true;
    }

    private List<String> studentRows(String excludedId) {
        List<String> rows = new ArrayList<>();
        for (Student student : students.getAllStudentRecords()) {
            if (!student.match(excludedId)) rows.add(student.toString());
        }
        return rows;
    }

    private List<String> courseRows(String excludedId) {
        List<String> rows = new ArrayList<>();
        for (Course course : courses.getAllCourseRecords()) {
            if (!course.match(excludedId)) rows.add(course.toRecord());
        }
        return rows;
    }

    private void save(String name, List<String> rows) throws RemoteException {
        try {
            TextStore.replace(directory.resolve(name), rows);
        } catch (IOException e) {
            System.err.println("Could not save " + name + ": " + e.getClass().getSimpleName());
            throw new RemoteException("Could not save " + name + ".");
        }
    }
}
