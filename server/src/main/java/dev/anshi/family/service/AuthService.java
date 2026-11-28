package dev.anshi.family.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import dev.anshi.common.BizException;
import dev.anshi.common.ErrorCode;
import dev.anshi.family.dto.LoginResp;
import dev.anshi.persistence.mapper.UserMapper;
import dev.anshi.persistence.po.UserPO;
import dev.anshi.security.JwtService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;

@Service
public class AuthService {

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final Clock clock;

    public AuthService(UserMapper userMapper, PasswordEncoder passwordEncoder, JwtService jwtService, Clock clock) {
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.clock = clock;
    }

    public Long register(String username, String rawPassword) {
        Long existing = userMapper.selectCount(
                new LambdaQueryWrapper<UserPO>().eq(UserPO::getUsername, username));
        if (existing > 0) {
            throw new BizException(ErrorCode.USERNAME_TAKEN);
        }
        UserPO user = new UserPO();
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        user.setCreatedAt(LocalDateTime.now(clock));
        userMapper.insert(user);
        return user.getId();
    }

    public LoginResp login(String username, String rawPassword) {
        UserPO user = userMapper.selectOne(
                new LambdaQueryWrapper<UserPO>().eq(UserPO::getUsername, username));
        if (user == null || !passwordEncoder.matches(rawPassword, user.getPasswordHash())) {
            throw new BizException(ErrorCode.LOGIN_FAILED);
        }
        return new LoginResp(jwtService.issueUserToken(user.getId()), user.getId(), user.getUsername());
    }
}
