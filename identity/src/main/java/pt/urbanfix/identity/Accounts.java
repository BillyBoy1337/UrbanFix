package pt.urbanfix.identity;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import pt.urbanfix.shared.AccountContracts.Role;

interface Accounts extends JpaRepository<Account, UUID> {
    Optional<Account> findByEmail(String email);
    List<Account> findByOperatorIdAndRoleAndSuspendedFalseOrderByDisplayNameAsc(UUID operatorId, Role role);
    @Query("""
            SELECT a FROM Account a
            WHERE (:query = '' OR locate(:query, lower(a.displayName)) > 0 OR locate(:query, lower(a.email)) > 0)
              AND (:role IS NULL OR a.role = :role)
              AND (:suspended IS NULL OR a.suspended = :suspended)
            """)
    Page<Account> search(@Param("query") String query, @Param("role") Role role,
                         @Param("suspended") Boolean suspended, Pageable page);

    List<Account> findByRoleOrderByDisplayNameAscIdAsc(Role role);

    boolean existsByOperatorIdAndRole(UUID operatorId, Role role);
}
