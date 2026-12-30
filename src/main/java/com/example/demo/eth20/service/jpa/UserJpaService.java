package com.example.demo.eth20.service.jpa;

import com.example.demo.common.CommonFunctions;
import com.example.demo.common.response.ResponseCode;
import com.example.demo.common.response.ResponseCodes;
import org.springframework.beans.factory.annotation.Autowired;

import com.example.demo.eth20.entity.UserAccount;
import com.example.demo.eth20.repository.UserAccountRepository;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional
public class UserJpaService {
    @Autowired
    private CommonFunctions commonFunctions;

    /** Shared response-code Bean injected by Spring at startup. */
    private final ResponseCodes responseCodes;

    private final UserAccountRepository repository;

    public UserAccount register(String username, String email) {
        username = commonFunctions.text(username, "username", 64).toLowerCase(Locale.ROOT);
        email = commonFunctions.text(email, "email", 254).toLowerCase(Locale.ROOT);
        if (!email.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")) {
            throw new IllegalArgumentException("Invalid email");
        }
        if (repository.existsByUsername(username) || repository.existsByEmail(email)) {
            throw responseCodes.exception(ResponseCode.USER_ALREADY_REGISTERED);
        }
        return repository.save(new UserAccount(username, email));
    }

    @Transactional(readOnly = true)
    public UserAccount get(Long id) {
        if (id == null || id <= 0) throw new IllegalArgumentException("Invalid user id");
        return repository.findById(id).orElseThrow(() ->
                responseCodes.exception(ResponseCode.USER_NOT_FOUND));
    }
}
