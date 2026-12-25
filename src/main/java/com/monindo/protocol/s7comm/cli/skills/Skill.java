package com.monindo.protocol.s7comm.cli.skills;

import java.util.List;
import java.util.Objects;

/**
 * One agent skill that the CLI ships: a directory with {@code SKILL.md}, its reference pages and its licence.
 * Immutable.
 *
 * @param name the name of the skill and of its directory, such as {@code s7-cli}
 * @param description the description of the front matter of {@code SKILL.md}
 * @param files the files of the skill, each with a path that starts with the name of the skill
 */
public record Skill(String name, String description, List<SkillFile> files) {

    /** Checks and copies the values. */
    public Skill {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(description, "description");
        files = List.copyOf(files);
    }
}
