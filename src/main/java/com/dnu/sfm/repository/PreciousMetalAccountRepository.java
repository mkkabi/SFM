package com.dnu.sfm.repository;

import com.dnu.sfm.model.MetalType;
import com.dnu.sfm.model.PreciousMetalAccount;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface PreciousMetalAccountRepository extends JpaRepository<PreciousMetalAccount, Long> {

    /**
     * All precious metal accounts holding the given metal, ordered by name.
     * Used to auto-select the account for a metal movement when the user owns
     * only one account of that metal.
     */
    List<PreciousMetalAccount> findAllByMetalTypeOrderByNameAsc(MetalType metalType);

}
