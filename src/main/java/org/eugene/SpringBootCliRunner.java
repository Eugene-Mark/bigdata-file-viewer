package org.eugene;

import org.springframework.boot.CommandLineRunner;
import javafx.application.Application;

public class SpringBootCliRunner implements CommandLineRunner {
    @Override
    public void run(String... args) {
        Application.launch(FXApplication.class, args);
    }
}
