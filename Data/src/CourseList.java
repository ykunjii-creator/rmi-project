
import java.io.BufferedReader;
import java.io.FileNotFoundException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.io.IOException;
import java.util.ArrayList;

public class CourseList {
	protected ArrayList<Course> vCourse;
	
	public CourseList(String sCourseFileName) throws FileNotFoundException, IOException {
        this.vCourse = new ArrayList<>();
        try (BufferedReader reader = Files.newBufferedReader(Paths.get(sCourseFileName))) {
            String row;
            while ((row = reader.readLine()) != null) {
                if (!row.trim().isEmpty()) this.vCourse.add(new Course(row));
            }
        }
	}

	public ArrayList<Course> getAllCourseRecords() {
		return this.vCourse;
	}

	public boolean isRegisteredCourse(String sCID) {
		for (int i = 0; i < this.vCourse.size(); i++) {
			Course objCourse = (Course) this.vCourse.get(i);
			if (objCourse.match(sCID)) {
				return true;
			}
		}
		return false;
	}
	
	public Course getCourse(String courseId) {
	    for (Course course : this.vCourse) {
	        if (course.match(courseId)) {
	            return course;
	        }
	    }
	    return null;
	}
}
