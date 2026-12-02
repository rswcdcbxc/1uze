package emu.grasscutter.game.city;

import dev.morphia.annotations.Entity;
import emu.grasscutter.net.proto.CityInfoOuterClass.CityInfo;
import lombok.*;

@Entity
public class CityInfoData {
    @Getter @Setter private int cityId;

    @Getter @Setter
    private int level = 1; // level of the city (include level SotS, level Frostbearing Trees, etc.)

    @Getter @Setter private int numCrystal = 0; // number of crystals in the city

    /**
     * Morphia rebuilds stored documents by calling a no-argument constructor and then setting the
     * fields. Without one it cannot decode a player that has saved city progress, and the failure
     * surfaces as a login error rather than a mapping warning.
     */
    public CityInfoData() {}

    public CityInfoData(int cityId) {
        this.cityId = cityId;
    }

    public CityInfo toProto() {
        return CityInfo.newBuilder()
                .setCityId(cityId)
                .setLevel(level)
                .setCrystalNum(numCrystal)
                .build();
    }
}
