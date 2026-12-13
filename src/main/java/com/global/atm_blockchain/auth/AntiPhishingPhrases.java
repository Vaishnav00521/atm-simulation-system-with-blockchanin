package com.global.atm_blockchain.auth;

import com.global.atm_blockchain.model.User;
import com.global.atm_blockchain.util.JwtUtil;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * The phrase shown before the password is asked for. Unknown names get one too, worked
 * out from a server key, so asking does not reveal which accounts exist.
 */
@Component
public class AntiPhishingPhrases {

    private static final String[] ADJECTIVES = {
            "Amber", "Bold", "Calm", "Clever", "Coral", "Crimson", "Dawn", "Eager", "Frosty", "Gentle",
            "Golden", "Hidden", "Ivory", "Jade", "Keen", "Lively", "Lunar", "Mellow", "Misty", "Noble",
            "Olive", "Polar", "Quiet", "Rapid", "Silver", "Solar", "Steady", "Sunny", "Swift", "Teal",
            "Velvet", "Violet"};
    private static final String[] NOUNS = {
            "Anchor", "Badger", "Beacon", "Canyon", "Cedar", "Comet", "Condor", "Delta", "Falcon", "Fjord",
            "Glacier", "Harbor", "Heron", "Island", "Lagoon", "Lantern", "Maple", "Meadow", "Meteor", "Otter",
            "Panda", "Pebble", "Pine", "Quartz", "Raven", "Reef", "River", "Saffron", "Summit", "Tiger",
            "Valley", "Willow"};

    private final JwtUtil jwtUtil;

    public AntiPhishingPhrases(JwtUtil jwtUtil) {
        this.jwtUtil = jwtUtil;
    }

    public String of(User user) {
        String chosen = user.getAntiPhishingPhrase();
        return chosen != null && !chosen.isBlank() ? chosen : derived(user.getUsername());
    }

    public String derived(String username) {
        byte[] mac = jwtUtil.keyedHash("anti-phishing|" + username.toLowerCase(Locale.ROOT));
        return ADJECTIVES[(mac[0] & 0xff) % ADJECTIVES.length] + " "
                + NOUNS[(mac[1] & 0xff) % NOUNS.length] + " "
                + (10 + (mac[2] & 0xff) % 90);
    }
}
