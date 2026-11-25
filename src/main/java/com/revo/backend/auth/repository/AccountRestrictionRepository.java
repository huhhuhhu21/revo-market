
package com.revo.backend.auth.repository;

import com.revo.backend.auth.entity.AccountRestriction;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface AccountRestrictionRepository
        extends JpaRepository<AccountRestriction, Long> {

    Optional<AccountRestriction>
    findByUser_IdAndReleasedAtIsNull(Long userId);
}
