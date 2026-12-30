package com.revo.backend.auth.repository;

import com.revo.backend.auth.entity.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;
public interface UserRepository
        extends JpaRepository<User, Long>, JpaSpecificationExecutor<User> {

    boolean existsByPhoneAndIdNot(String phone, Long id);

    boolean existsByEmail(String email);

    boolean existsByPhone(String phone);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :userId")
    Optional<User> findByIdForUpdate(
            @Param("userId") Long userId
    );

    /**
     * Khóa chia sẻ (SELECT ... FOR SHARE) để đồng bộ với luồng hạn chế tài khoản (User[X])
     * mà vẫn tương thích với S-lock khóa ngoại khi INSERT notifications (chống deadlock InnoDB).
     */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select u from User u where u.id = :userId")
    Optional<User> findByIdForShare(
            @Param("userId") Long userId
    );
    Optional<User> findByEmail(String email);

    Optional<User> findByPhone(String phone);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM User u WHERE u.email = :email")
    Optional<User> findByEmailForUpdate(
            @Param("email") String email
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM User u WHERE u.phone = :phone")
    Optional<User> findByPhoneForUpdate(
            @Param("phone") String phone
    );


    List<User> findAllByRoleAndStatus(
            User.Role role,
            User.Status status
    );

}