
import java.io.BufferedReader;
import java.io.FileNotFoundException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.io.IOException;
import java.util.ArrayList;

public class StudentList {
	protected ArrayList<Student> vStudent;
	
	public StudentList(String sStudentFileName) throws FileNotFoundException, IOException {
        this.vStudent = new ArrayList<>();
        try (BufferedReader reader = Files.newBufferedReader(Paths.get(sStudentFileName))) {
            String row;
            while ((row = reader.readLine()) != null) {
                if (!row.trim().isEmpty()) this.vStudent.add(new Student(row));
            }
        }
	}

	public ArrayList<Student> getAllStudentRecords() {
		return this.vStudent;
	}

	public boolean isRegisteredStudent(String sSID) {
		for (int i = 0; i < this.vStudent.size(); i++) {
			Student objStudent = (Student) this.vStudent.get(i);
			if (objStudent.match(sSID)) {
				return true;
			}
		}
		return false;
	}
	
	public Student getStudent(String studentId) {
	    for (Student student : this.vStudent) {
	        if (student.match(studentId)) {
	            return student;
	        }
	    }
	    return null;
	}
}
