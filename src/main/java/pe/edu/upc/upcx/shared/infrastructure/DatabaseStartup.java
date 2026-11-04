package pe.edu.upc.upcx.shared.infrastructure;

import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/** Lazy controllers must never make liveness succeed before schema validation and migration have finished. */
@Component
@Lazy(false)
@DependsOnDatabaseInitialization
public final class DatabaseStartup {}
