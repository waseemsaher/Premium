package com.youtubelite.app;
import java.util.*;
import android.content.pm.verify.domain.DomainVerificationUserState;

public class LinkSetupTest {
    public static void main(String[] args) {
        Map<String,Integer> map = new HashMap<>();
        List<String> all = Arrays.asList("youtu.be","www.youtube.com","youtube.com","m.youtube.com","music.youtube.com");
        check(LinkSetup.missing(map,true).equals(all));
        for (String host : all) map.put(host, DomainVerificationUserState.DOMAIN_STATE_SELECTED);
        check(LinkSetup.missing(map,true).isEmpty());
        check(LinkSetup.missing(map,false).equals(all));
        map.put("youtu.be",DomainVerificationUserState.DOMAIN_STATE_NONE);
        map.put("www.youtube.com",DomainVerificationUserState.DOMAIN_STATE_VERIFIED);
        check(LinkSetup.missing(map,true).equals(Arrays.asList("youtu.be")));
        map.remove("m.youtube.com");
        check(LinkSetup.missing(map,true).equals(Arrays.asList("youtu.be","m.youtube.com")));
        System.out.println("5 Android domain selection state tests passed");
    }
    private static void check(boolean b){if(!b)throw new AssertionError();}
}
