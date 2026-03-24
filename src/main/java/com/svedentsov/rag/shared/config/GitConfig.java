package com.svedentsov.rag.shared.config;

import com.svedentsov.rag.agent.config.GitProperties;
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class GitConfig {

    @Bean
    public UsernamePasswordCredentialsProvider usernamePasswordCredentialsProvider(GitProperties gitProperties) {
        return new UsernamePasswordCredentialsProvider(gitProperties.personalAccessToken(), "");
    }
}
