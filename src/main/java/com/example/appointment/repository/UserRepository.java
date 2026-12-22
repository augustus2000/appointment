package com.example.appointment.repository;

import com.example.appointment.domain.Role;
import com.example.appointment.domain.UserStatus;
import com.example.appointment.entity.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByOpenIdAndRole(String openId, Role role);

    /** 扫码绑定：按一次性绑定码找待绑定的师傅记录 */
    Optional<User> findByBindToken(String bindToken);

    boolean existsByOpenIdAndRole(String openId, Role role);

    /** 登录时收集该 openid 下的所有身份（顾客 / 师傅 / 管理员） */
    List<User> findAllByOpenIdOrderByIdAsc(String openId);

    /** 后台预建、还没绑定 openid 的记录（用于把老管理员记录绑定到第一个登录的 openid） */
    Optional<User> findFirstByRoleAndOpenIdIsNullOrderByIdAsc(Role role);

    List<User> findByRoleAndStatusOrderByIdAsc(Role role, UserStatus status);

    List<User> findByRoleOrderByIdAsc(Role role);

    long countByRole(Role role);

    @Query("""
            select u from User u
            where u.role = :role
              and (:keyword is null or u.nickname like concat('%', :keyword, '%')
                   or u.phone like concat('%', :keyword, '%'))
            order by u.id asc
            """)
    Page<User> search(@Param("role") Role role, @Param("keyword") String keyword, Pageable pageable);

    @Query("""
            select u from User u
            where u.role = :role
              and u.status = com.example.appointment.domain.UserStatus.ACTIVE
              and (:keyword is null
                   or u.nickname like concat('%', :keyword, '%')
                   or u.realName like concat('%', :keyword, '%')
                   or u.phone like concat('%', :keyword, '%'))
            order by u.id asc
            """)
    List<User> searchActive(@Param("role") Role role, @Param("keyword") String keyword);

    @Query("""
            select u from User u
            where u.role = :role
              and (:keyword is null or u.nickname like concat('%', :keyword, '%')
                   or u.phone like concat('%', :keyword, '%'))
            order by u.id asc
            """)
    List<User> searchList(@Param("role") Role role, @Param("keyword") String keyword);
}