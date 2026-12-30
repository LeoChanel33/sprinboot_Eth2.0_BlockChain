package com.example.demo.eth20.service.jpa;

import com.example.demo.common.CommonFunctions;
import com.example.demo.common.response.ResponseCode;
import com.example.demo.common.response.ResponseCodes;
import org.springframework.beans.factory.annotation.Autowired;

import com.example.demo.eth20.entity.PlatformAccount;
import com.example.demo.eth20.entity.UserAccount;
import com.example.demo.eth20.repository.PlatformAccountRepository;
import java.util.List;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional
public class CrossPlatformJpaService {
    @Autowired
    private CommonFunctions commonFunctions;

    /** Shared response-code Bean injected by Spring at startup. */
    private final ResponseCodes responseCodes;

    private final PlatformAccountRepository repository;
    private final UserJpaService users;

    public PlatformAccount link(Long userId, String platform, String externalAccountId) {
        UserAccount user = users.get(userId);
        platform = commonFunctions.text(platform, "platform", 64).toLowerCase(Locale.ROOT);
        externalAccountId = commonFunctions.text(externalAccountId, "externalAccountId", 255);
        if (repository.existsByUserIdAndPlatform(userId, platform)
                || repository.existsByPlatformAndExternalAccountId(platform, externalAccountId)) {
            throw responseCodes.exception(ResponseCode.PLATFORM_ALREADY_LINKED);
        }
        return repository.save(new PlatformAccount(user, platform, externalAccountId));
    }

    @Transactional(readOnly = true)
    public List<PlatformAccount> list(Long userId) {
        users.get(userId);
        return repository.findByUserId(userId);
    }
}
