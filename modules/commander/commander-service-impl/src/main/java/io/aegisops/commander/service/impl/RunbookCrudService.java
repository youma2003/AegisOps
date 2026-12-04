package io.aegisops.commander.service.impl;

import io.aegisops.commander.dal.RunbookRepository;
import io.aegisops.commander.infra.Runbook;
import io.aegisops.core.infra.Checks;
import io.aegisops.core.infra.error.ConflictException;
import io.aegisops.core.infra.error.NotFoundException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.util.List;

/** CRUD service of runbooks: the only class that uses {@link RunbookRepository}. */
@Service
class RunbookCrudService {

    private final RunbookRepository repository;

    RunbookCrudService(RunbookRepository repository) {
        this.repository = repository;
    }

    /** Every runbook, ordered by code. */
    List<Runbook> findAll() {
        return repository.findAll();
    }

    boolean exists(String code) {
        Checks.notBlank(code, "code");
        return repository.existsByCode(code);
    }

    /** @throws NotFoundException (404) if no runbook has this code */
    Runbook get(String code) {
        Checks.notBlank(code, "code");
        return repository.findByCode(code).orElseThrow(() -> new NotFoundException("Runbook", code));
    }

    /**
     * Stores a new runbook.
     *
     * @throws ConflictException (409) if the code is already used: checked first, and also when two creations
     *                           of the same code race (the database UNIQUE constraint refuses the second one)
     */
    Runbook create(Runbook runbook) {
        if (repository.existsByCode(runbook.code())) {
            throw codeTaken(runbook.code());
        }
        try {
            return repository.save(runbook);
        } catch (DataIntegrityViolationException race) {
            throw codeTaken(runbook.code());
        }
    }

    private static ConflictException codeTaken(String code) {
        return new ConflictException(CommanderErrors.RUNBOOK_CODE_TAKEN, "Runbook code " + code + " is already used");
    }
}
