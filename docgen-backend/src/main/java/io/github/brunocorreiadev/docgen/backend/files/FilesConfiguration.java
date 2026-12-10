package io.github.brunocorreiadev.docgen.backend.files;

import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class FilesConfiguration {

  @Bean
  RepositoryPathPolicy repositoryPathPolicy(DataDirectory dataDirectory) {
    return RepositoryPathPolicy.forCurrentSystem(dataDirectory);
  }
}
