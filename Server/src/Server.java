import java.rmi.Naming;
import java.rmi.RemoteException;
import java.rmi.server.UnicastRemoteObject;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.concurrent.ConcurrentHashMap;

public class Server extends UnicastRemoteObject implements ServerIF {
    private static final long serialVersionUID = 1L;
    private static final SecureRandom RANDOM = new SecureRandom();
    private final DataIF data;
    private final String dataKey;
    private final long sessionMillis;
    private final ConcurrentHashMap<String, Session> sessions = new ConcurrentHashMap<>();

    private static final class Session {
        final String userId;
        final boolean admin;
        final long expiresAt;

        Session(String userId, boolean admin, long expiresAt) {
            this.userId = userId;
            this.admin = admin;
            this.expiresAt = expiresAt;
        }
    }

    private Server(DataIF data, String dataKey, long sessionSeconds) throws RemoteException {
        this.data = data;
        this.dataKey = dataKey;
        this.sessionMillis = Duration.ofSeconds(sessionSeconds).toMillis();
    }

    public static void main(String[] args) throws Exception {
        String key = System.getenv("RMI_DATA_KEY");
        if (key == null || Base64.getDecoder().decode(key).length != 32) {
            throw new IllegalStateException("Set RMI_DATA_KEY using AccountList key.");
        }
        long sessionSeconds = Long.getLong("rmi.sessionSeconds", 1800L);
        if (sessionSeconds < 1 || sessionSeconds > 1800) {
            throw new IllegalArgumentException("Session lifetime must be between 1 and 1800 seconds.");
        }
        DataIF data = (DataIF) Naming.lookup("Data");
        data.getAllCourseData(key); // Check the Data connection before publishing the Server.
        Server server = new Server(data, key, sessionSeconds);
        try {
            Naming.rebind("Server", server);
        } catch (Exception e) {
            UnicastRemoteObject.unexportObject(server, true);
            throw e;
        }
        System.out.println("Server is ready !!!");
    }

    @Override
    public String registerStudentAccount(String studentId, String password, String studentInfo)
            throws RemoteException {
        return data.registerStudentAccount(dataKey, studentId, password, studentInfo);
    }

    @Override
    public String login(String userId, String password) throws RemoteException {
        String role = data.authenticate(dataKey, userId, password);
        if (role == null) return null;

        long now = System.currentTimeMillis();
        sessions.values().removeIf(session -> now >= session.expiresAt);
        Session session = new Session(userId, "ADMIN".equals(role), now + sessionMillis);
        byte[] randomBytes = new byte[32];
        String token;
        do {
            RANDOM.nextBytes(randomBytes);
            token = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
        } while (sessions.putIfAbsent(token, session) != null);
        return token;
    }

    private Session requireSession(String token) throws RemoteException {
        Session session = token == null || token.length() != 43 ? null : sessions.get(token);
        if (session == null) throw new RemoteException("Authentication required.");
        if (System.currentTimeMillis() >= session.expiresAt) {
            sessions.remove(token, session);
            throw new RemoteException("Session expired. Log in again.");
        }
        return session;
    }

    private Session requireAdmin(String token) throws RemoteException {
        Session session = requireSession(token);
        if (!session.admin) throw new RemoteException("Administrator permission required.");
        return session;
    }

    private String studentId(Session session, String requestedId) throws RemoteException {
        if (session.admin) return requestedId;
        if (!session.userId.equals(requestedId)) throw new RemoteException("Access to another student denied.");
        return session.userId;
    }

    @Override
    public void logout(String token) throws RemoteException {
        Session session = requireSession(token);
        sessions.remove(token, session);
        SystemLogger.log(session.userId, "EXIT");
    }

    @Override
    public boolean isAdmin(String token) throws RemoteException {
        return requireSession(token).admin;
    }

    @Override
    public ArrayList<Student> getAllStudentData(String token) throws RemoteException {
        Session session = requireSession(token);
        SystemLogger.log(session.userId, "LIST_STUDENTS");
        return data.getAllStudentData(dataKey);
    }

    @Override
    public ArrayList<Course> getAllCourseData(String token) throws RemoteException {
        Session session = requireSession(token);
        SystemLogger.log(session.userId, "LIST_COURSES");
        return data.getAllCourseData(dataKey);
    }

    @Override
    public Student getStudent(String token, String id) throws RemoteException {
        return data.getStudent(dataKey, studentId(requireSession(token), id));
    }

    @Override
    public ArrayList<Course> getCompletedCourseData(String token, String id) throws RemoteException {
        Session session = requireSession(token);
        String target = studentId(session, id);
        SystemLogger.log(session.userId, "LIST_COMPLETED_COURSES");
        return data.getCompletedCourseData(dataKey, target);
    }

    @Override
    public ArrayList<Course> getRegisteredCourses(String token, String id) throws RemoteException {
        Session session = requireSession(token);
        String target = studentId(session, id);
        SystemLogger.log(session.userId, "LIST_REGISTERED_COURSES");
        return data.getRegisteredCourses(dataKey, target);
    }

    @Override
    public ArrayList<Student> getRegisteredStudents(String token, String courseId) throws RemoteException {
        Session session = requireSession(token);
        SystemLogger.log(session.userId, "LIST_REGISTERED_STUDENTS");
        return data.getRegisteredStudents(dataKey, courseId);
    }

    @Override
    public String registerCourse(String token, String id, String courseId) throws RemoteException {
        Session session = requireSession(token);
        String target = studentId(session, id);
        SystemLogger.log(session.userId, "REGISTER_COURSE");
        return data.registerCourse(dataKey, target, courseId);
    }

    @Override
    public String cancelCourse(String token, String id, String courseId) throws RemoteException {
        Session session = requireSession(token);
        String target = studentId(session, id);
        SystemLogger.log(session.userId, "CANCEL_COURSE");
        return data.cancelCourse(dataKey, target, courseId);
    }

    @Override
    public String addStudent(String token, String record) throws RemoteException {
        Session session = requireAdmin(token);
        SystemLogger.log(session.userId, "ADD_STUDENT");
        return data.addStudent(dataKey, record);
    }

    @Override
    public String deleteStudent(String token, String id) throws RemoteException {
        Session session = requireAdmin(token);
        SystemLogger.log(session.userId, "DELETE_STUDENT");
        return data.deleteStudent(dataKey, id);
    }

    @Override
    public String addCourse(String token, String record) throws RemoteException {
        Session session = requireAdmin(token);
        SystemLogger.log(session.userId, "ADD_COURSE");
        return data.addCourse(dataKey, record);
    }

    @Override
    public String deleteCourse(String token, String id) throws RemoteException {
        Session session = requireAdmin(token);
        SystemLogger.log(session.userId, "DELETE_COURSE");
        return data.deleteCourse(dataKey, id);
    }
}
