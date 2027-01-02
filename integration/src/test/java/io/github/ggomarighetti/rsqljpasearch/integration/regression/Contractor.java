package io.github.ggomarighetti.rsqljpasearch.integration.regression;

import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;

@Entity
@DiscriminatorValue("CONTRACTOR")
public class Contractor extends Staff {
    protected Contractor() {
    }

    public Contractor(String name, Team team) {
        super(name, team);
    }
}
