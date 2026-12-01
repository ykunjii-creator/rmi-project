import java.rmi.Remote;
import java.rmi.RemoteException;
import java.util.ArrayList;

public interface ServerIF extends Remote {
    ArrayList<Student> getAllStudentData(String token) throws RemoteException;

    ArrayList<Course> getAllCourseData(String token) throws RemoteException;

    Student getStudent(String token, String studentId) throws RemoteException;

    ArrayList<Course> getCompletedCourseData(String token, String studentId) throws RemoteException;

    ArrayList<Course> getRegisteredCourses(String token, String studentId) throws RemoteException;

    String registerCourse(String token, String studentId, String courseId) throws RemoteException;

    ArrayList<Student> getRegisteredStudents(String token, String courseId) throws RemoteException;

    // studentInfo is "FirstName LastName Department" for a new student ID, or null for an existing student.
    String registerStudentAccount(String studentId, String password, String studentInfo) throws RemoteException;

    String login(String id, String password) throws RemoteException;

    void logout(String token) throws RemoteException;

    String cancelCourse(String token, String studentId, String courseId) throws RemoteException;
    boolean isAdmin(String token) throws RemoteException;
    String addStudent(String token, String record) throws RemoteException;
    String deleteStudent(String token, String id) throws RemoteException;
    String addCourse(String token, String record) throws RemoteException;
    String deleteCourse(String token, String id) throws RemoteException;
}
