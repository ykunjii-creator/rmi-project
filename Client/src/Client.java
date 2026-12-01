import java.io.BufferedReader;
import java.io.Console;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStreamReader;
import java.rmi.Naming;
import java.rmi.RemoteException;
import java.util.ArrayList;
import java.util.Arrays;

public class Client {
    public static void main(String[] args) throws Exception {
        BufferedReader reader = new BufferedReader(new InputStreamReader(System.in));
        ServerIF server = (ServerIF) Naming.lookup("Server");
        String token = null;
        try {
            String id = null;
            while (token == null) {
                System.out.println("\n1. Login");
                System.out.println("2. Register Student Account");
                System.out.println("3. Exit");
                String choice = input(reader, "Select: ").trim();
                if ("1".equals(choice)) {
                    id = input(reader, "Login ID: ").trim();
                    token = server.login(id, password(reader, "Password: "));
                    if (token == null) System.out.println("Invalid ID or password.");
                } else if ("2".equals(choice)) {
                    registerStudentAccount(reader, server);
                } else if ("3".equals(choice) || "X".equalsIgnoreCase(choice)) {
                    System.out.println("Program terminated.");
                    return;
                } else {
                    System.out.println("Invalid choice.");
                }
            }
            System.out.println("Login successful.");
            boolean admin = server.isAdmin(token);

            while (true) {
                showMenu(admin);
                String choice = input(reader, "").trim();
                if (choice.equalsIgnoreCase("X")) break;
                try {
                    handleChoice(reader, server, token, id, admin, choice);
                } catch (RemoteException e) {
                    Throwable cause = e;
                    while (cause.getCause() != null) cause = cause.getCause();
                    System.out.println(cause.getMessage());
                    if ("Session expired. Log in again.".equals(cause.getMessage())
                            || "Authentication required.".equals(cause.getMessage())) break;
                }
            }
        } catch (EOFException e) {
            // Piped input or the terminal was closed.
        } finally {
            if (token != null) {
                try {
                    server.logout(token);
                } catch (RemoteException e) {
                    // The session may already have expired or the server may have stopped.
                }
            }
        }
        System.out.println("Program terminated.");
    }

    private static void registerStudentAccount(BufferedReader reader, ServerIF server) throws IOException {
        String id = input(reader, "Student ID: ").trim();
        String password = password(reader, "New password (at least 12 characters): ");
        String confirmation = password(reader, "Confirm password: ");
        if (!password.equals(confirmation)) {
            System.out.println("Passwords do not match.");
            return;
        }
        try {
            String result = server.registerStudentAccount(id, password, null);
            if ("Student not found.".equals(result)) {
                // New student ID: the student record and the account are registered together.
                System.out.println("New student ID. Enter student information.");
                String info = input(reader, "First name: ").trim() + " "
                        + input(reader, "Last name: ").trim() + " "
                        + input(reader, "Department: ").trim();
                result = server.registerStudentAccount(id, password, info);
            }
            System.out.println(result);
        } catch (RemoteException e) {
            System.out.println("Account registration failed. Check the server and try again.");
        }
    }

    private static String input(BufferedReader reader, String prompt) throws IOException {
        Console console = System.console();
        String value;
        if (console == null) {
            System.out.print(prompt);
            value = reader.readLine();
        } else {
            value = console.readLine("%s", prompt);
        }
        if (value == null) throw new EOFException();
        // Windows PowerShell prefixes piped input with a UTF-8 BOM.
        return value.startsWith("﻿") ? value.substring(1) : value;
    }

    private static String password(BufferedReader reader, String prompt) throws IOException {
        Console console = System.console();
        if (console == null) return input(reader, prompt);
        char[] password = console.readPassword("%s", prompt);
        if (password == null) throw new EOFException();
        try {
            return new String(password);
        } finally {
            Arrays.fill(password, '\0');
        }
    }

    private static void showMenu(boolean admin) {
        System.out.println("\n******************** MENU ********************");
        System.out.println("1. List Students");
        System.out.println("2. List Courses");
        System.out.println("3. List Registered Courses by Student");
        System.out.println("4. List Registered Students by Course");
        System.out.println("5. List Completed Courses by Student");
        System.out.println("6. Register Course");
        System.out.println("7. Cancel Course");
        if (admin) {
            System.out.println("8. Add Student");
            System.out.println("9. Delete Student");
            System.out.println("10. Add Course");
            System.out.println("11. Delete Course");
        }
        System.out.println("X. Exit");
    }

    private static void handleChoice(BufferedReader reader, ServerIF server, String token,
            String id, boolean admin, String choice) throws IOException {
        switch (choice) {
            case "1":
                showstuinfo(server.getAllStudentData(token));
                break;
            case "2":
                showcourinfo(server.getAllCourseData(token));
                break;
            case "3":
                showCourses(server.getRegisteredCourses(token, target(reader, id, admin)),
                        "No registered courses.");
                break;
            case "4":
                ArrayList<Student> students = server.getRegisteredStudents(token, input(reader, "Course ID: ").trim());
                if (students.isEmpty()) System.out.println("No registered students.");
                else showstuinfo(students);
                break;
            case "5":
                showCourses(server.getCompletedCourseData(token, target(reader, id, admin)),
                        "Student not found or no completed courses.");
                break;
            case "6":
                System.out.println(server.registerCourse(token, target(reader, id, admin),
                        input(reader, "Course ID: ").trim()));
                break;
            case "7":
                System.out.println(server.cancelCourse(token, target(reader, id, admin),
                        input(reader, "Course ID: ").trim()));
                break;
            case "8":
                System.out.println(server.addStudent(token,
                        input(reader, "Student ID FirstName LastName Department [CompletedCourseIDs]: ")));
                break;
            case "9":
                System.out.println(server.deleteStudent(token, input(reader, "Student ID: ").trim()));
                break;
            case "10":
                System.out.println(server.addCourse(token,
                        input(reader, "Course ID Professor Name Day Start End [PrerequisiteIDs]: ")));
                break;
            case "11":
                System.out.println(server.deleteCourse(token, input(reader, "Course ID: ").trim()));
                break;
            default:
                System.out.println("Invalid choice.");
        }
    }

    private static String target(BufferedReader reader, String id, boolean admin) throws IOException {
        return admin ? input(reader, "Student ID: ").trim() : id;
    }

    private static void showCourses(ArrayList<Course> courses, String emptyMessage) {
        if (courses.isEmpty()) System.out.println(emptyMessage);
        else showcourinfo(courses);
    }

	private static void showcourinfo(ArrayList<Course> courses) {
		System.out.printf("%-10s | %-10s | %-35s | %-5s | %-5s | %-5s | %s%n",
				        "CourseNum", "Professor", "CourseName",
				        "Day", "Start", "End", "PreCourseList");
		
				System.out.println("------------------------------------------------------------------------------------------------------");
		
		for (Course course : courses) {
			
			System.out.printf("%-10s | %-10s | %-35s | %-5s | %-5d | %-5d | %s%n",
			        course.getCourseNum(),
			        course.getProfessor(),
			        course.getCourseName(),
			        course.getDay(),
			        course.getStartTime(),
			        course.getEndTime(),
			        course.getPreCourses());
		}
	}

	private static void showstuinfo(ArrayList<Student> students) {
		System.out.printf("%-10s | %-15s | %-5s | %s%n",
				"StudentID", "Name", "Dpt", "CompletedCourseList");
		
		System.out.println("------------------------------------------------------------------");
		
		for (Student student : students) {
			System.out.printf("%-10s | %-15s | %-5s | %s%n",
					student.getStudentId(),
					student.getName(),
					student.getdepartment(),
					student.getCompletedCourses());
		}
	}
}
