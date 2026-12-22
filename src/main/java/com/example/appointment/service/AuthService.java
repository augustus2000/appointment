package com.example.appointment.service;

import com.example.appointment.common.BizException;
import com.example.appointment.domain.Role;
import com.example.appointment.domain.UserStatus;
import com.example.appointment.dto.IdentityVO;
import com.example.appointment.dto.LoginResponse;
import com.example.appointment.dto.ProfileUpdateRequest;
import com.example.appointment.dto.UserVO;
import com.example.appointment.dto.WorkerBindRequest;
import com.example.appointment.dto.WxChooseRequest;
import com.example.appointment.dto.WxLoginRequest;
import com.example.appointment.dto.WxLoginResponse;
import com.example.appointment.dto.WxProfileRequest;
import com.example.appointment.entity.User;
import com.example.appointment.repository.UserRepository;
import com.example.appointment.security.JwtService;
import com.example.appointment.security.WxTicket;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 登录与个人资料。系统只支持微信 openid 登录，不存在账号、密码、手机号登录。
 * <p>
 * 首次登录（openid 未出现过）先返回 needProfile，让用户在完善资料页填昵称头像性别，
 * 由 /api/auth/wx-profile 创建顾客账号并下发 token。
 */
@Service
@RequiredArgsConstructor
public class AuthService {

    private static final String PHONE_PATTERN = "^1\\d{10}$";

    private final UserRepository userRepository;
    private final JwtService jwtService;
    private final WeChatService weChatService;

    /**
     * 微信登录：code 换 openid，按 openid 查身份。
     * 无记录 → 需要完善资料；一条 → 直接登录；多条 → 返回票据让前端选身份。
     */
    @Transactional
    public WxLoginResponse wxLogin(WxLoginRequest request) {
        String openId = weChatService.resolveOpenId(request.code(), request.openId());
        if (!StringUtils.hasText(openId)) {
            throw new BizException("未获取到微信身份，请重新登录");
        }
        List<User> identities = userRepository.findAllByOpenIdOrderByIdAsc(openId);
        identities.forEach(this::assertNotBanned);

        if (identities.isEmpty()) {
            return WxLoginResponse.needProfile(jwtService.generateProfileTicket(openId));
        }
        if (identities.size() > 1) {
            List<IdentityVO> options = identities.stream().map(AuthService::toIdentity).toList();
            String ticket = jwtService.generateTicket(openId, identities.stream().map(User::getId).toList());
            return WxLoginResponse.needChoose(ticket, options);
        }
        return login(identities.get(0));
    }

    /**
     * 首次登录完善资料：用登录票据里的 openid 建顾客账号。
     * 并发重复提交时以库里已有记录为准，不会建出两条。
     */
    @Transactional
    public LoginResponse completeProfile(WxProfileRequest request) {
        String openId = jwtService.parseProfileTicket(request.ticket());
        if (!StringUtils.hasText(openId)) {
            throw new BizException(400, "资料填写已过期，请重新登录");
        }
        User existing = userRepository.findByOpenIdAndRole(openId, Role.USER).orElse(null);
        if (existing != null) {
            assertNotBanned(existing);
            return new LoginResponse(jwtService.generate(existing.getId(), openId, existing.getRole()),
                    UserVO.from(existing));
        }
        String phone = request.phone() == null ? "" : request.phone().trim();
        if (StringUtils.hasText(phone) && !phone.matches(PHONE_PATTERN)) {
            throw new BizException("手机号格式不正确，可留空");
        }
        User user = new User();
        user.setOpenId(openId);
        user.setRole(Role.USER);
        user.setStatus(UserStatus.ACTIVE);
        user.setNickname(request.nickname().trim());
        user.setAvatar(StringUtils.hasText(request.avatar()) ? request.avatar().trim() : null);
        user.setGender(normalizeGender(request.gender()));
        user.setPhone(StringUtils.hasText(phone) ? phone : null);
        userRepository.save(user);
        return new LoginResponse(jwtService.generate(user.getId(), openId, user.getRole()), UserVO.from(user));
    }

    /**
     * 师傅扫码绑定：把当前微信的 openid 写到后台预建的「待绑定」师傅记录上。
     * <p>
     * 绑定码一次性、30 分钟过期；同一个微信只能绑定一条师傅记录。
     * 绑定成功后顺带确保这个 openid 有一条顾客记录（幂等），这样他下次登录会看到「顾客 / 师傅」两个身份。
     * 返回的 token 直接是师傅身份，扫码后可以立刻进工作台。
     */
    @Transactional
    public LoginResponse bindWorker(WorkerBindRequest request) {
        String bindCode = request.bindCode() == null ? "" : request.bindCode().trim().toUpperCase();
        if (!StringUtils.hasText(bindCode)) {
            throw new BizException("请填写绑定码");
        }
        User worker = userRepository.findByBindToken(bindCode)
                .orElseThrow(() -> new BizException("绑定码无效，请让管理员重新生成"));
        if (worker.getRole() != Role.WORKER) {
            throw new BizException("绑定码无效，请让管理员重新生成");
        }
        if (StringUtils.hasText(worker.getOpenId())) {
            throw new BizException("该师傅已经完成绑定，无需重复扫码");
        }
        if (worker.getBindExpire() == null || worker.getBindExpire().isBefore(LocalDateTime.now())) {
            throw new BizException("绑定码已过期（30 分钟内有效），请让管理员重新生成");
        }
        String openId = weChatService.resolveOpenId(request.code(), request.openId());
        if (!StringUtils.hasText(openId)) {
            throw new BizException("未获取到微信身份，请重新扫码");
        }
        if (userRepository.existsByOpenIdAndRole(openId, Role.WORKER)) {
            throw new BizException("该微信已经绑定过师傅身份，无需重复绑定");
        }
        User customer = userRepository.findByOpenIdAndRole(openId, Role.USER).orElse(null);
        if (customer == null) {
            customer = new User();
            customer.setOpenId(openId);
            customer.setRole(Role.USER);
            customer.setStatus(UserStatus.ACTIVE);
            customer.setNickname("微信用户");
            userRepository.save(customer);
        } else {
            assertNotBanned(customer);
        }
        worker.setOpenId(openId);
        worker.setStatus(UserStatus.ACTIVE);
        worker.setBindToken(null);
        worker.setBindExpire(null);
        userRepository.save(worker);
        return new LoginResponse(jwtService.generate(worker.getId(), openId, worker.getRole()),
                UserVO.from(worker));
    }

    /** 多身份选择：票据校验通过且 id 在票据白名单内，才签发正式 token */
    @Transactional(readOnly = true)
    public LoginResponse wxChoose(WxChooseRequest request) {
        WxTicket ticket = jwtService.parseTicket(request.ticket());
        if (ticket == null) {
            throw new BizException(400, "身份选择已过期，请重新登录");
        }
        if (!ticket.ids().contains(request.userId())) {
            throw new BizException(403, "身份不合法");
        }
        User user = requireUser(request.userId());
        assertNotBanned(user);
        return new LoginResponse(jwtService.generate(user.getId(), user.getOpenId(), user.getRole()),
                UserVO.from(user));
    }

    private WxLoginResponse login(User user) {
        return WxLoginResponse.loggedIn(jwtService.generate(user.getId(), user.getOpenId(), user.getRole()),
                UserVO.from(user));
    }

    private void assertNotBanned(User user) {
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new BizException(403, "账号已被封禁，请联系管理员");
        }
    }

    private static IdentityVO toIdentity(User user) {
        String roleText = switch (user.getRole()) {
            case WORKER -> "师傅";
            case ADMIN -> "管理员";
            default -> "顾客";
        };
        String name = StringUtils.hasText(user.getNickname()) ? user.getNickname() : "微信用户";
        String sub = switch (user.getRole()) {
            case WORKER -> "接单与代客预约";
            case ADMIN -> "管理后台";
            default -> "预约服务";
        };
        return new IdentityVO(user.getId(), user.getRole().code(), roleText, name, sub);
    }

    private static String blankToNull(String text) {
        if (text == null) {
            return null;
        }
        String trimmed = text.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static Integer normalizeGender(Integer gender) {
        if (gender == null) {
            return null;
        }
        return (gender == 1 || gender == 2) ? gender : 0;
    }

    @Transactional(readOnly = true)
    public UserVO me(Long userId) {
        return UserVO.from(requireUser(userId));
    }

    @Transactional
    public UserVO updateProfile(Long userId, ProfileUpdateRequest request) {
        User user = requireUser(userId);
        if (user.getRole() == Role.WORKER) {
            if (!StringUtils.hasText(request.avatar())) {
                throw new BizException("请上传头像");
            }
            if (!StringUtils.hasText(request.expertiseField())) {
                throw new BizException("请填写擅长领域");
            }
            if (!StringUtils.hasText(request.expertiseIntro())) {
                throw new BizException("请填写擅长简介");
            }
            user.setAvatar(request.avatar().trim());
            user.setExpertiseField(request.expertiseField().trim());
            user.setExpertiseIntro(request.expertiseIntro().trim());
        } else if (StringUtils.hasText(request.avatar())) {
            user.setAvatar(request.avatar().trim());
        }
        if (StringUtils.hasText(request.nickname())) {
            user.setNickname(request.nickname().trim());
        }
        // 手机号：传空字符串表示清空，不传（null）表示不改
        if (request.phone() != null) {
            String phone = blankToNull(request.phone());
            if (phone != null && !phone.matches(PHONE_PATTERN)) {
                throw new BizException("手机号格式不正确");
            }
            // 手机号只作联系号码，不再影响登录，可以自行修改或清空
            user.setPhone(phone);
        }
        // 真实姓名：传空字符串表示清空，不传（null）表示不改
        if (request.realName() != null) {
            user.setRealName(blankToNull(request.realName()));
        }
        if (request.gender() != null) {
            user.setGender(normalizeGender(request.gender()));
        }
        if (user.getRole() == Role.ADMIN) {
            user.setExpertiseField(null);
        }
        userRepository.save(user);
        return UserVO.from(user);
    }

    public User requireUser(Long userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> BizException.notFound("用户不存在"));
    }
}