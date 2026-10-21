package pe.edu.upc.upcx.acceptance;

import io.cucumber.spring.CucumberContextConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import pe.edu.upc.upcx.iam.infrastructure.mail.OtpMailer;

/** The whole application for every scenario; codes go to a mock mailer instead of a real mailbox. */
@CucumberContextConfiguration
@SpringBootTest(properties = "upcx.mail-provider=smtp")
public class CucumberSpringConfiguration {
    @MockitoBean OtpMailer mail;
}
