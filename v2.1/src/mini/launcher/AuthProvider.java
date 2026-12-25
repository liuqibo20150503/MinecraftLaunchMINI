package mini.launcher;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

public interface AuthProvider {

    String username();
    String uuid();
    String accessToken();
    String userType();

    /** Skin-site API root for authlib-injector, or null for vanilla auth. */
    default String skinSite() {
        return null;
    }

    /** Offline account. The UUID follows the vanilla OfflinePlayer algorithm. */
    class Offline implements AuthProvider {
        private final String name;
        private final String uuid;

        public Offline(String name) {
            this.name = name;
            this.uuid = UUID.nameUUIDFromBytes(
                            ("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8))
                    .toString().replace("-", "");
        }

        @Override public String username()    { return name; }
        @Override public String uuid()        { return uuid; }
        @Override public String accessToken() { return "0"; }
        @Override public String userType()    { return "legacy"; }
    }

    /**
     * A LittleSkin (Blessing Skin) Yggdrasil session. The access token is issued
     * by the skin site and must be paired with authlib-injector at launch time.
     */
    class LittleSkin implements AuthProvider {
        private final String name;
        private final String uuid;
        private final String accessToken;
        private final String skinSite;

        public LittleSkin(String name, String uuid, String accessToken, String skinSite) {
            this.name = name;
            this.uuid = uuid.replace("-", "");
            this.accessToken = accessToken;
            this.skinSite = skinSite;
        }

        @Override public String username()    { return name; }
        @Override public String uuid()        { return uuid; }
        @Override public String accessToken() { return accessToken; }
        @Override public String userType()    { return "mojang"; }
        @Override public String skinSite()    { return skinSite; }
    }

    /** Reserved for a future Microsoft device-code flow. */
    class Microsoft implements AuthProvider {
        private final String name;

        public Microsoft(String name) {
            this.name = name;
        }

        @Override public String username()    { return name; }
        @Override public String uuid()        { return "00000000000000000000000000000000"; }
        @Override public String accessToken() { return "0"; }
        @Override public String userType()    { return "msa"; }
    }
}
