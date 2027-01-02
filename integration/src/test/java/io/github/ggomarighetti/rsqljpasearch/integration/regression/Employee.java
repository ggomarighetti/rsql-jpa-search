package io.github.ggomarighetti.rsqljpasearch.integration.regression;

import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;

@Entity
@DiscriminatorValue("EMPLOYEE")
public class Employee extends Staff {
    private Integer level;

    protected Employee() {
    }

    public Employee(String name, Team team, Integer level) {
        super(name, team);
        this.level = level;
    }

    public Integer getLevel() {
        return level;
    }
}
