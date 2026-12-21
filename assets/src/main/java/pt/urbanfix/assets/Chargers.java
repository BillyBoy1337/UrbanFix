package pt.urbanfix.assets;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface Chargers extends JpaRepository<Charger, UUID> {}
