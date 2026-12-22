package com.example.appointment.service;

import com.example.appointment.common.BizException;
import com.example.appointment.common.PageResult;
import com.example.appointment.domain.ItemStatus;
import com.example.appointment.domain.Role;
import com.example.appointment.domain.UserStatus;
import com.example.appointment.dto.AppointmentVO;
import com.example.appointment.dto.ItemRequest;
import com.example.appointment.dto.UserVO;
import com.example.appointment.dto.WorkerBindVO;
import com.example.appointment.dto.WorkerRequest;
import com.example.appointment.dto.WorkerVO;
import com.example.appointment.entity.ServiceItem;
import com.example.appointment.entity.User;
import com.example.appointment.repository.AppointmentRepository;
import com.example.appointment.repository.ServiceItemRepository;
import com.example.appointment.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 管理员端：用户管理、师傅管理、服务项目管理、预约调整。
 */
@Service
@RequiredArgsConstructor
public class AdminService {

    /** 师傅绑定码有效期（分钟） */
    private static final int BIND_CODE_TTL_MINUTES = 30;
    private static final SecureRandom BIND_RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final AppointmentRepository appointmentRepository;
    private final ServiceItemRepository itemRepository;
    private final AppointmentService appointmentService;

    /* ==================== 用户管理 ==================== */

    @Transactional(readOnly = true)
    public PageResult<UserVO> listUsers(String keyword, int page, int size) {
        Pageable pageable = PageRequest.of(Math.max(page, 1) - 1, Math.min(Math.max(size, 1), 100));
        Page<User> result = userRepository.search(Role.USER, blankToNull(keyword), pageable);
        return PageResult.of(result, UserVO::from);
    }

    @Transactional
    public UserVO updateUserStatus(Long userId, String status) {
        User user = requireUser(userId, Role.USER);
        user.setStatus(parseUserStatus(status));
        userRepository.save(user);
        return UserVO.from(user);
    }

    @Transactional(readOnly = true)
    public List<AppointmentVO> listAppointmentsOfUser(Long userId) {
        requireUser(userId, Role.USER);
        return appointmentService.toVOs(appointmentRepository.findTop50ByUserIdOrderByCreateTimeDescIdDesc(userId));
    }

    /* ==================== 师傅管理 ==================== */

    @Transactional(readOnly = true)
    public List<WorkerVO> listWorkers(String keyword) {
        return userRepository.searchList(Role.WORKER, blankToNull(keyword)).stream()
                .map(WorkerVO::from).toList();
    }

    /**
     * 新建师傅：先落一条「待绑定」记录（open_id 为空），同时生成 30 分钟有效的一次性绑定码。
     * 管理员把绑定码/二维码给师傅扫，扫码后才拿到 openid。
     */
    @Transactional
    public WorkerBindVO createWorker(WorkerRequest request) {
        User worker = new User();
        worker.setRole(Role.WORKER);
        worker.setStatus(UserStatus.PENDING);
        worker.setNickname(request.nickname().trim());
        worker.setAvatar(request.avatar());
        worker.setPhone(blankToNull(request.phone()));
        worker.setExpertiseField(request.expertiseField());
        worker.setExpertiseIntro(request.expertiseIntro());
        applyBindCode(worker);
        userRepository.save(worker);
        return toBindVO(worker);
    }

    /** 编辑师傅：只改资料，openid 不在这里改（绑定关系由扫码流程维护） */
    @Transactional
    public WorkerVO updateWorker(Long workerId, WorkerRequest request) {
        User worker = requireUser(workerId, Role.WORKER);
        worker.setNickname(request.nickname().trim());
        worker.setAvatar(request.avatar());
        worker.setPhone(blankToNull(request.phone()));
        worker.setExpertiseField(request.expertiseField());
        worker.setExpertiseIntro(request.expertiseIntro());
        userRepository.save(worker);
        return WorkerVO.from(worker);
    }

    /** 重新生成绑定码：旧码立即失效，返回新码与过期时间 */
    @Transactional
    public WorkerBindVO refreshBindCode(Long workerId) {
        User worker = requireUser(workerId, Role.WORKER);
        if (worker.getOpenId() != null && !worker.getOpenId().isEmpty()) {
            throw new BizException("该师傅已完成微信绑定，无需再生成绑定码");
        }
        applyBindCode(worker);
        userRepository.save(worker);
        return toBindVO(worker);
    }

    /** 取当前有效的绑定码（不刷新），用于生成二维码图片 */
    @Transactional(readOnly = true)
    /** 取当前有效的绑定码（未绑定的师傅才有），用于生成邀请二维码 */
    public String bindCodeOf(Long workerId) {
        User worker = requireUser(workerId, Role.WORKER);
        if (StringUtils.hasText(worker.getOpenId())) {
            throw new BizException("该师傅已完成微信绑定");
        }
        if (!StringUtils.hasText(worker.getBindToken())) {
            throw new BizException("邀请已过期，请点「重新生成」");
        }
        return worker.getBindToken();
    }

    private void applyBindCode(User worker) {
        String code;
        do {
            code = randomBindCode();
        } while (userRepository.findByBindToken(code).isPresent());
        worker.setBindToken(code);
        worker.setBindExpire(LocalDateTime.now().plusMinutes(BIND_CODE_TTL_MINUTES));
    }

    private static WorkerBindVO toBindVO(User worker) {
        return new WorkerBindVO(WorkerVO.from(worker), worker.getBindToken(),
                worker.getBindExpire() == null ? null : worker.getBindExpire().toString());
    }

    /** 8 位绑定码，去掉容易看错的 I/O/0/1，方便口头报给师傅 */
    private static String randomBindCode() {
        String alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        StringBuilder sb = new StringBuilder(8);
        for (int i = 0; i < 8; i++) {
            sb.append(alphabet.charAt(BIND_RANDOM.nextInt(alphabet.length())));
        }
        return sb.toString();
    }

    /**
     * 作废 / 启用师傅。
     * <p>
     * 师傅一旦建立就不允许删除（历史预约要留档），只在这两个状态之间切换：
     * 作废 = banned（不能被预约、不能登录），启用 = active。
     * 没绑定微信的师傅点「启用」时，回到 pending（待绑定），等他扫码绑定后自动变 active。
     */
    @Transactional
    public WorkerVO updateWorkerStatus(Long workerId, String status) {
        User worker = requireUser(workerId, Role.WORKER);
        UserStatus next = parseUserStatus(status);
        if (next == UserStatus.ACTIVE && !StringUtils.hasText(worker.getOpenId())) {
            next = UserStatus.PENDING;
        }
        if (next == UserStatus.BANNED) {
            // 作废后原来的绑定码立即失效，避免作废的师傅还能扫码绑定
            worker.setBindToken(null);
            worker.setBindExpire(null);
        }
        worker.setStatus(next);
        userRepository.save(worker);
        return WorkerVO.from(worker);
    }

    /** 师傅不允许物理删除：有预约记录要留档，没有记录也可能被顾客记住，统一改为「作废」 */
    @Transactional
    public void deleteWorker(Long workerId) {
        requireUser(workerId, Role.WORKER);
        throw new BizException("师傅不支持删除，请改为「作废」；历史预约记录需要保留");
    }

    @Transactional(readOnly = true)
    public List<AppointmentVO> listAppointmentsOfWorker(Long workerId) {
        requireUser(workerId, Role.WORKER);
        return appointmentService.toVOs(
                appointmentRepository.findAll((root, query, cb) -> cb.equal(root.get("workerId"), workerId)).stream()
                        .sorted((a, b) -> b.getAppointDate().compareTo(a.getAppointDate()))
                        .limit(50).toList());
    }

    /* ==================== 服务项目管理 ==================== */

    @Transactional(readOnly = true)
    public List<ServiceItem> listItems() {
        return itemRepository.findAllByOrderByBuiltinAscIdAsc();
    }

    @Transactional
    public ServiceItem createItem(ItemRequest request) {
        String name = request.itemName().trim();
        if (itemRepository.existsByItemName(name)) {
            throw new BizException("项目名称已存在");
        }
        ServiceItem item = new ServiceItem();
        item.setItemName(name);
        item.setItemDesc(request.itemDesc());
        item.setPrice(normalizePrice(request.price()));
        item.setStatus(ItemStatus.ACTIVE);
        item.setBuiltin(false);
        itemRepository.save(item);
        return item;
    }

    @Transactional
    public ServiceItem updateItem(Long itemId, ItemRequest request) {
        ServiceItem item = requireItem(itemId);
        String name = request.itemName().trim();
        if (!name.equals(item.getItemName()) && itemRepository.existsByItemName(name)) {
            throw new BizException("项目名称已存在");
        }
        if (item.isBuiltin() && !"其他".equals(name)) {
            throw new BizException("内置项目不允许改名");
        }
        item.setItemName(name);
        item.setItemDesc(request.itemDesc());
        item.setPrice(normalizePrice(request.price()));
        itemRepository.save(item);
        return item;
    }

    /** 原价：允许留空（老项目还没定价），留空存 null，账单上就不显示这一行 */
    private java.math.BigDecimal normalizePrice(java.math.BigDecimal price) {
        if (price == null) {
            return null;
        }
        if (price.signum() < 0) {
            throw new BizException("原价不能为负数");
        }
        return price.setScale(2, java.math.RoundingMode.HALF_UP);
    }

    @Transactional
    public ServiceItem updateItemStatus(Long itemId, String status) {
        ServiceItem item = requireItem(itemId);
        try {
            item.setStatus(ItemStatus.valueOf(status.trim().toUpperCase()));
        } catch (IllegalArgumentException ex) {
            throw new BizException("非法的项目状态：" + status);
        }
        itemRepository.save(item);
        return item;
    }

    @Transactional
    public void deleteItem(Long itemId) {
        ServiceItem item = requireItem(itemId);
        if (item.isBuiltin()) {
            throw new BizException("内置项目「其他」不可删除");
        }
        if (appointmentRepository.countByItemId(itemId) > 0) {
            throw new BizException("该项目已被预约使用，不能删除，请改为「停用」");
        }
        itemRepository.delete(item);
    }

    /* ==================== 工具方法 ==================== */

    private User requireUser(Long userId, Role role) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> BizException.notFound("用户不存在"));
        if (user.getRole() != role) {
            throw new BizException("目标账号角色不匹配");
        }
        return user;
    }

    private ServiceItem requireItem(Long itemId) {
        return itemRepository.findById(itemId)
                .orElseThrow(() -> BizException.notFound("服务项目不存在"));
    }

    private UserStatus parseUserStatus(String status) {
        try {
            return UserStatus.valueOf(status.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new BizException("非法的账号状态：" + status);
        }
    }

    private String blankToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }
}