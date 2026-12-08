package com.lightchase.network;
import com.google.gson.*;
import java.lang.reflect.*;
import java.util.*;
/** Strict structural validation before Gson can substitute defaults or ignore typos.
 * Cross-field/gameplay constraints remain the receiving state machine's responsibility. */
final class BodyValidator {
    private static final Set<String> NULLABLE=new HashSet<>(Arrays.asList(
        "RoomState.matchId","RoomPlayer.role","PlayerView.opponent","PlayerView.thief",
        "ThiefPrivate.carriedMaterialId","ThiefPrivate.card","InteractionView.candidate","InteractionView.active",
        "ActorPose.aimRad","ActorPose.beam","VisibleOpponent.aimRad","VisibleOpponent.beam",
        "InteractionTarget.expectedCardId",
        "MatchResult.winner","MatchResult.departedPlayerId"));
    static void validate(JsonElement e,Type type){
        if(e==null||e.isJsonNull())bad();
        if(type instanceof ParameterizedType){
            ParameterizedType p=(ParameterizedType)type;
            if(p.getRawType()!=List.class||!e.isJsonArray())bad();
            Type itemType=p.getActualTypeArguments()[0];
            for(JsonElement item:e.getAsJsonArray()){
                // The wire contract keeps two inventory slots and represents an empty slot as null.
                if(item.isJsonNull()&&itemType instanceof Class<?> itemClass
                        &&itemClass.getSimpleName().equals("ItemInstance"))continue;
                validate(item,itemType);
            }
            return;
        }
        Class<?> c=(Class<?>)type;
        if(c==Double.class)c=double.class;
        if(c==Long.class)c=long.class;
        if(c==Integer.class)c=int.class;
        if(c==String.class){if(!e.isJsonPrimitive()||!e.getAsJsonPrimitive().isString())bad();return;}
        if(c==boolean.class){if(!e.isJsonPrimitive()||!e.getAsJsonPrimitive().isBoolean())bad();return;}
        if(c.isEnum()){
            validate(e,String.class);boolean found=false;
            for(Object value:c.getEnumConstants())if(((Enum<?>)value).name().equals(e.getAsString()))found=true;
            if(!found)bad();return;
        }
        if(c==int.class||c==long.class||c==double.class){
            if(!e.isJsonPrimitive()||!e.getAsJsonPrimitive().isNumber())bad();
            try{
                if(c==int.class)e.getAsBigDecimal().intValueExact();
                else if(c==long.class){long n=e.getAsBigDecimal().longValueExact();if(n<0||n>9007199254740991L)bad();}
                else if(!Double.isFinite(e.getAsDouble()))bad();
            }catch(ArithmeticException | NumberFormatException ex){bad();}return;
        }
        if(!e.isJsonObject())bad();
        JsonObject o=e.getAsJsonObject();Set<String> names=new HashSet<>();
        // Android's record desugaring makes isRecord() false, so V2Schema reaches this branch
        // with a record whose fields are private; getFields() would be empty there.
        for(Field f:c.getDeclaredFields()){
            if(Modifier.isStatic(f.getModifiers())||f.isSynthetic())continue;
            names.add(f.getName());JsonElement value=o.get(f.getName());
            if(value==null)bad();
            if(value.isJsonNull()){if(!NULLABLE.contains(c.getSimpleName()+"."+f.getName()))bad();}
            else validate(value,f.getGenericType());
        }
        if(!o.keySet().equals(names))bad();
        if(c.getSimpleName().equals("RoomPlayer"))oneOf(o,"connection","CONNECTED","SUSPECT");
        if(c.getSimpleName().equals("InteractionView"))oneOf(o,"blockedReason","NONE","INVISIBLE","MOVING","NO_TARGET","RELEASE_REQUIRED","IN_TRANSIT","INVENTORY_FULL","CARD_SLOT_FULL","CARD_REQUIRED","WRONG_CARD","ROLE_FORBIDDEN","TARGET_GONE");
        if(c.getSimpleName().equals("PlayerView")){
            boolean police=o.get("role").getAsString().equals("POLICE");
            if(police!=o.get("thief").isJsonNull())bad();
        }
    }
    private static void oneOf(JsonObject o,String key,String... values){if(!Arrays.asList(values).contains(o.get(key).getAsString()))bad();}
    private static void bad(){throw new IllegalArgumentException("BAD_MESSAGE");}
}
