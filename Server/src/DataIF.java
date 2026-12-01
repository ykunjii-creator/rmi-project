import java.rmi.Remote;
import java.rmi.RemoteException;
import java.util.ArrayList;

public interface DataIF extends Remote {
    ArrayList<Student> getAllStudentData(String key) throws RemoteException;

    ArrayList<Course> getAllCourseData(String key) throws RemoteException;

    Student getStudent(String key, String studentId) throws RemoteException;

    ArrayList<Course> getCompletedCourseData(String key, String studentId) throws RemoteException;

    ArrayList<Course> getRegisteredCourses(String key, String studentId) throws RemoteException;

    String registerCourse(String key, String studentId, String courseId) throws RemoteException;

    ArrayList<Student> getRegisteredStudents(String key, String courseId) throws RemoteException;

    String registerStudentAccount(String key, String studentId, String password, String studentInfo)
            throws RemoteException;

    String authenticate(String key, String id, String password) throws RemoteException;

    String cancelCourse(String key, String studentId, String courseId) throws RemoteException;
    String addStudent(String key, String record) throws RemoteException;
    String deleteStudent(String key, String id) throws RemoteException;
    String addCourse(String key, String record) throws RemoteException;
    String deleteCourse(String key, String id) throws RemoteException;
}
