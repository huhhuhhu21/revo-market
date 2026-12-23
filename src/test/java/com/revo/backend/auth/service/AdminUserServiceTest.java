package com.revo.backend.auth.service;

import com.revo.backend.auth.dto.AdminUserPageResponse;
import com.revo.backend.auth.entity.User;
import com.revo.backend.auth.repository.AccountRestrictionRepository;
import com.revo.backend.auth.repository.UserRepository;
import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.listing.repository.ListingRepository;
import com.revo.backend.report.repository.ReportRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;

import java.lang.reflect.Field;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AdminUserServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private AccountRestrictionRepository restrictionRepository;

    @Mock
    private ReportRepository reportRepository;

    @Mock
    private ListingRepository listingRepository;

    @InjectMocks
    private AdminUserService adminUserService;

    @Test
    void rejectsNonAdminAndInactiveAdminWith403() throws Exception {
        User normalUser = userWithRoleAndStatus(10L, User.Role.USER, User.Status.ACTIVE);
        when(userRepository.findById(10L)).thenReturn(Optional.of(normalUser));

        BusinessException userEx = assertThrows(
                BusinessException.class,
                () -> adminUserService.getUsers(10L, null, null, null, null, null, null, 0, 20)
        );
        assertEquals(ErrorCode.FORBIDDEN, userEx.getErrorCode());
        assertEquals(HttpStatus.FORBIDDEN, userEx.getErrorCode().getHttpStatus());

        User restrictedAdmin = userWithRoleAndStatus(11L, User.Role.ADMIN, User.Status.RESTRICTED);
        when(userRepository.findById(11L)).thenReturn(Optional.of(restrictedAdmin));

        BusinessException inactiveAdminEx = assertThrows(
                BusinessException.class,
                () -> adminUserService.getUsers(11L, null, null, null, null, null, null, 0, 20)
        );
        assertEquals(ErrorCode.FORBIDDEN, inactiveAdminEx.getErrorCode());

        when(userRepository.findById(99L)).thenReturn(Optional.empty());
        BusinessException missingEx = assertThrows(
                BusinessException.class,
                () -> adminUserService.getUsers(99L, null, null, null, null, null, null, 0, 20)
        );
        assertEquals(ErrorCode.FORBIDDEN, missingEx.getErrorCode());
    }

    @Test
    void validatesPaginationAndAllFilterParameters() throws Exception {
        User admin = userWithRoleAndStatus(1L, User.Role.ADMIN, User.Status.ACTIVE);
        when(userRepository.findById(1L)).thenReturn(Optional.of(admin));

        // Phân trang không hợp lệ -> INVALID_PAGINATION
        assertError(ErrorCode.INVALID_PAGINATION,
                () -> adminUserService.getUsers(1L, null, null, null, null, null, null, -1, 20));
        assertError(ErrorCode.INVALID_PAGINATION,
                () -> adminUserService.getUsers(1L, null, null, null, null, null, null, 0, 0));
        assertError(ErrorCode.INVALID_PAGINATION,
                () -> adminUserService.getUsers(1L, null, null, null, null, null, null, 0, 101));
        assertError(ErrorCode.INVALID_PAGINATION,
                () -> adminUserService.getUsers(1L, null, null, null, null, null, null, Integer.MAX_VALUE, 2));

        // status sai -> INVALID_STATUS_FILTER
        assertError(ErrorCode.INVALID_STATUS_FILTER,
                () -> adminUserService.getUsers(1L, null, "BANNED", null, null, null, null, 0, 20));

        // role / boolean / keyword > 100 ký tự sai -> INVALID_FILTER
        assertError(ErrorCode.INVALID_FILTER,
                () -> adminUserService.getUsers(1L, null, null, "SUPERADMIN", null, null, null, 0, 20));
        assertError(ErrorCode.INVALID_FILTER,
                () -> adminUserService.getUsers(1L, null, null, null, "yes", null, null, 0, 20));
        assertError(ErrorCode.INVALID_FILTER,
                () -> adminUserService.getUsers(1L, null, null, null, null, "1", null, 0, 20));
        assertError(ErrorCode.INVALID_FILTER,
                () -> adminUserService.getUsers(1L, null, null, null, null, null, "maybe", 0, 20));
        assertError(ErrorCode.INVALID_FILTER,
                () -> adminUserService.getUsers(1L, "a".repeat(101), null, null, null, null, null, 0, 20));
    }

    @Test
    void shortCircuitsBatchQueriesWhenPageIsEmpty() throws Exception {
        User admin = userWithRoleAndStatus(1L, User.Role.ADMIN, User.Status.ACTIVE);
        when(userRepository.findById(1L)).thenReturn(Optional.of(admin));
        when(userRepository.findAll(ArgumentMatchers.<Specification<User>>any(), any(Pageable.class)))
                .thenReturn(Page.empty());

        AdminUserPageResponse response = adminUserService.getUsers(
                1L, "   ", "ALL", "ALL", null, null, null, 0, 20
        );

        assertTrue(response.items().isEmpty());
        assertEquals(0L, response.totalElements());
        assertFalse(response.hasNext());
        verifyNoInteractions(restrictionRepository, reportRepository, listingRepository);
    }

    private static void assertError(ErrorCode expected, Runnable action) {
        BusinessException ex = assertThrows(BusinessException.class, action::run);
        assertEquals(expected, ex.getErrorCode());
    }

    private static User userWithRoleAndStatus(Long id, User.Role role, User.Status status) throws Exception {
        User user = new User("Test User", "u" + id + "@test.local", null, "$2a$10$hash");
        setField(user, "id", id);
        setField(user, "role", role);
        setField(user, "status", status);
        return user;
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
}
