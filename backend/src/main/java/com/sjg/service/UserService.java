package com.sjg.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.sjg.dto.PageResult;
import com.sjg.dto.ResetPasswordRequest;
import com.sjg.entity.User;
import com.sjg.exception.BusinessException;
import com.sjg.exception.ContentConflictException;
import com.sjg.mapper.UserMapper;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
public class UserService {

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;

    public UserService(UserMapper userMapper, PasswordEncoder passwordEncoder) {
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
    }

    public PageResult<User> list(int page, int size, String keyword, String status) {
        LambdaQueryWrapper<User> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(keyword)) {
            wrapper.like(User::getUsername, keyword);
        }
        if (StringUtils.hasText(status)) {
            wrapper.eq(User::getStatus, status);
        }
        wrapper.select(User::getId, User::getUsername, User::getRole, User::getStatus, User::getCreatedAt);
        wrapper.orderByDesc(User::getId);
        Page<User> result = userMapper.selectPage(new Page<>(page, size), wrapper);
        return new PageResult<>(result.getRecords(), result.getTotal(), page, size);
    }

    @Transactional
    public void approve(Long id) {
        updateStatus(lockUser(id), "pending", "approved");
    }

    @Transactional
    public void reject(Long id) {
        updateStatus(lockUser(id), "pending", "rejected");
    }

    @Transactional
    public void disable(Long id, String operator) {
        User account = userMapper.selectOne(new LambdaQueryWrapper<User>()
                .select(User::getId).eq(User::getUsername, operator));
        if (account == null) throw new ContentConflictException("当前账号已失效，请重新登录");
        Long actorId = account.getId();
        if (actorId.equals(id)) throw new ContentConflictException("不能禁用当前登录账号");

        // 先锁较小主键。互相禁用时，后到的事务必须重新核对操作者仍是有效管理员。
        User first = lockUser(Math.min(actorId, id));
        User second = lockUser(Math.max(actorId, id));
        User actor = first.getId().equals(actorId) ? first : second;
        if (!actor.getUsername().equals(operator) || !"approved".equals(actor.getStatus())
                || !"admin".equals(actor.getRole())) {
            throw new ContentConflictException("当前账号已无管理权限，请重新登录");
        }
        updateStatus(first.getId().equals(id) ? first : second, "approved", "disabled");
    }

    @Transactional
    public void enable(Long id) {
        updateStatus(lockUser(id), "disabled", "approved");
    }

    @Transactional
    public void resetPassword(Long id, ResetPasswordRequest request) {
        PasswordPolicy.validate(request.getNewPassword());
        User user = lockUser(id);
        user.setPassword(passwordEncoder.encode(request.getNewPassword()));
        saveAndInvalidateSessions(user);
    }

    private void updateStatus(User user, String expected, String status) {
        if (!expected.equals(user.getStatus())) {
            throw new ContentConflictException("账号状态已变化，请刷新列表后重试");
        }
        user.setStatus(status);
        saveAndInvalidateSessions(user);
    }

    private User lockUser(Long id) {
        User user = ContentWrite.lockById(userMapper, id);
        if (user == null) throw new BusinessException("用户不存在");
        return user;
    }

    private void saveAndInvalidateSessions(User user) {
        user.setCredentialVersion(user.getCredentialVersion() == null ? 1L : user.getCredentialVersion() + 1);
        ContentWrite.requireOne(userMapper.updateById(user));
    }
}
