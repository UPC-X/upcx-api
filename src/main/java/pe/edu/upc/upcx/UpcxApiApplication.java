package pe.edu.upc.upcx;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class UpcxApiApplication {

	public static void main(String[] args) {
		SpringApplication.run(UpcxApiApplication.class, args);
	}

}
