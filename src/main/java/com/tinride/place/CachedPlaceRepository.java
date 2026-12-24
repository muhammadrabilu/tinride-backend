package com.tinride.place;

import org.springframework.data.jpa.repository.JpaRepository;

public interface CachedPlaceRepository extends JpaRepository<CachedPlace, String> {
}
