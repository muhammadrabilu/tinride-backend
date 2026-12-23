package com.tinride.auth;

import com.tinride.common.PhoneNumbers;
import com.tinride.user.User;
import com.tinride.user.UserRepository;
import com.tinride.user.UserRole;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Admins can't sign up through an app: ADMIN_PHONE in .env becomes the first admin account at start-up. */
@Component
public class AdminAccount implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminAccount.class);

    private final UserRepository users;
    private final AuthProperties properties;

    public AdminAccount(UserRepository users, AuthProperties properties) {
        this.users = users;
        this.properties = properties;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (properties.adminPhone() == null || properties.adminPhone().isBlank()) return;
        String phone = PhoneNumbers.normalize(properties.adminPhone());
        if (users.findByPhoneNumber(phone).isPresent()) return;
        User admin = new User(phone, UserRole.ADMIN);
        admin.setName("Tin HQ admin");
        admin.setVerified(true);
        users.save(admin);
        log.info("Created the admin account for {}", phone);
    }
}
