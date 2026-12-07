package com.popcon.event.service;

import com.popcon.event.domain.Region;
import com.popcon.event.mapper.AddressRegionMapper;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * [P][C] 관계자가 입력한 주소 글자에서 장소의 시·도/시·군·구 코드를 찾는다 (venue.sido_code, sigungu_code).
 * 지역 필터(?sido=)와 지역 탭이 이 코드로 행사를 찾으므로 등록·수정할 때 채운다.
 * 주소 검색(카카오 우편번호)은 "서울 중구 세종대로 110"처럼 시·도를 줄여 쓰고, region에는 "서울특별시"처럼 들어 있어
 * 이름·별칭이 같거나, 줄인 이름이 이름의 앞부분이거나, "충북"을 "충청북도"로 풀어 같으면 같은 시·도로 본다.
 * 후보가 둘 이상이거나 없으면 비워 둔다 (틀린 지역보다 빈 지역이 낫다).
 * TODO(확인 필요): 좌표(lat·lng)는 지오코딩 API가 없어 채우지 않는다.
 */
@Component
public class AddressRegionResolver {

    /** 찾은 지역 코드. 못 찾은 쪽은 null */
    public record RegionCodes(String sidoCode, String sigunguCode) {
        public static final RegionCodes NONE = new RegionCodes(null, null);
    }

    /** "충북" → "충청북도" 처럼 두 글자로 줄여 쓰는 도 이름의 앞 글자 */
    private static final Map<Character, String> PROVINCE_PREFIX = Map.of('충', "충청", '경', "경상", '전', "전라");

    private final AddressRegionMapper mapper;

    public AddressRegionResolver(AddressRegionMapper mapper) {
        this.mapper = mapper;
    }

    public RegionCodes resolve(String address) {
        if (address == null || address.isBlank()) return RegionCodes.NONE;
        return resolve(address, mapper.findAll());
    }

    static RegionCodes resolve(String address, List<Region> regions) {
        String[] tokens = address.trim().split("\\s+");
        List<Region> sidos = regions.stream()
                .filter(r -> r.getLevel() == 1 && matchesSido(tokens[0], r))
                .toList();
        if (sidos.size() != 1) return RegionCodes.NONE;
        Region sido = sidos.get(0);
        return new RegionCodes(sido.getRegionCode(), sigunguCode(tokens, sido.getRegionCode(), regions));
    }

    private static boolean matchesSido(String token, Region region) {
        String name = region.getName();
        if (name == null) return false;
        if (name.equals(token) || aliases(region).contains(token)) return true;
        if (token.length() >= 2 && name.startsWith(token)) return true;
        // "서울시", "부산시"처럼 직접 친 주소
        if (token.length() >= 3 && token.endsWith("시") && name.startsWith(token.substring(0, token.length() - 1))) {
            return true;
        }
        return token.length() == 2 && (token.charAt(1) == '북' || token.charAt(1) == '남')
                && PROVINCE_PREFIX.containsKey(token.charAt(0))
                && name.equals(PROVINCE_PREFIX.get(token.charAt(0)) + token.charAt(1) + "도");
    }

    /**
     * 시·도 다음 낱말. 구가 있는 시는 region에 "수원시 팔달구"처럼 두 낱말로 있으므로 두 낱말을 먼저 본다.
     * 시 이름만 맞고 그 아래 구가 따로 있으면 어느 구인지 모르므로 비운다.
     */
    private static String sigunguCode(String[] tokens, String sidoCode, List<Region> regions) {
        if (tokens.length < 2) return null;
        List<Region> children = regions.stream()
                .filter(r -> r.getLevel() == 2 && sidoCode.equals(r.getParentCode()) && r.getName() != null)
                .toList();
        if (tokens.length >= 3) {
            String twoWords = tokens[1] + " " + tokens[2];
            String code = soleCode(children.stream().filter(r -> r.getName().equals(twoWords)).toList());
            if (code != null) return code;
        }
        String word = tokens[1];
        if (children.stream().anyMatch(r -> r.getName().startsWith(word + " "))) return null;
        return soleCode(children.stream().filter(r -> r.getName().equals(word)).toList());
    }

    private static String soleCode(List<Region> matches) {
        return matches.size() == 1 ? matches.get(0).getRegionCode() : null;
    }

    private static List<String> aliases(Region region) {
        if (region.getAliases() == null) return List.of();
        return Arrays.stream(region.getAliases().split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).toList();
    }
}
