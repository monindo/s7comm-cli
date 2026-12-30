package com.monindo.protocol.s7comm.cli.ui;

import com.monindo.protocol.s7comm.cli.config.SiteProfile;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The site that is open in the page. A change of the site makes a new one. Each task keeps the one of its start, so that no task
 * goes to another site. Immutable.
 *
 * @param epoch     the number of the change: a request with an older number is refused
 * @param chosen    whether the person, or the start, chose. Before, no task reaches a CPU
 * @param name      the name of the site profile, or {@code null} without a site
 * @param profile   the site profile as {@code --site} takes it, or {@code null}
 * @param settings  what the profile says about itself
 * @param certified the CPUs of the profile that have a certificate there: the page trusts no other one for them
 * @param readOnly  why the changes are refused, or {@code null} when they are allowed
 * @param timeout   the time to wait for an answer, in place of the one of the profile
 * @param reports   whether each task prints anomaly reports, also when the profile does not say it
 * @param from      where the last two come from: {@code start} or {@code session}
 */
public record OpenSite(long epoch, boolean chosen, String name, String profile, SiteProfile.Settings settings, Set<String> certified,
        String readOnly, Optional<String> timeout, boolean reports, String from) {

    private static final SiteProfile.Settings NONE = new SiteProfile.Settings(Optional.empty(), Optional.empty(), false);

    /** Copies the names. */
    public OpenSite {
        certified = Set.copyOf(certified);
    }

    /** No site. */
    public static OpenSite none(boolean chosen, String readOnly) {
        return new OpenSite(0, chosen, null, null, NONE, Set.of(), readOnly, Optional.empty(), false, "start");
    }

    /** The site of a profile. */
    public static OpenSite of(SiteProfile p, String profile, String readOnly) {
        return new OpenSite(0, true, p.name(), profile, p.settings(), p.cpus().entrySet().stream().filter(e -> e.getValue().plus()
                .certificate().isPresent()).map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet()), readOnly,
                Optional.empty(), false, "start");
    }

    /** The same site with settings of the start, or of the session. */
    public OpenSite with(Optional<String> wait, boolean print, String source) {
        return new OpenSite(epoch, chosen, name, profile, settings, certified, readOnly, wait, print, source);
    }

    OpenSite at(long number) {
        return new OpenSite(number, chosen, name, profile, settings, certified, readOnly, timeout, reports, from);
    }

    /** Whether it is a profile of the configuration directory, and not a file that the person named by its path. */
    boolean saved() {
        return name != null && name.equals(profile);
    }

    /** The name, or an empty text: a key for what belongs to one site only. */
    String key() {
        return name == null ? "" : name;
    }

    private static Map<String, Object> setting(Object value, String from) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("value", value);
        m.put("from", from);
        return m;
    }

    /** What the page gets. */
    Map<String, Object> json() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("epoch", epoch);
        m.put("chosen", chosen);
        m.put("site", name);
        m.put("saved", saved());
        m.put("description", settings.description().orElse(null));
        m.put("readOnly", readOnly);
        m.put("timeout", setting(timeout.or(settings::timeout).orElse(null), timeout.isPresent() ? from
                : settings.timeout().isPresent() ? "profile" : "default"));
        m.put("anomalyReports", setting(reports || settings.anomalyReports(), reports ? from
                : settings.anomalyReports() ? "profile" : "default"));
        return m;
    }

    /** Gives the sites. */
    public interface Sites {

        /**
         * Opens a site.
         *
         * @param name the name of a profile, or {@code null} for no site
         * @return the site, with the lock of the start and of the profile
         * @throws RuntimeException if the profile cannot be read; the message is for the person
         */
        OpenSite open(String name);

        /** The names of the profiles. */
        List<String> names();
    }
}
