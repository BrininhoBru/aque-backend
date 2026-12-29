package com.aque.pluggy;

import com.aque.asset.Asset;
import com.aque.asset.AssetSource;
import com.aque.asset.AssetType;
import com.aque.asset.dto.response.IgnoredPosition;
import com.aque.asset.dto.response.IgnoredPosition.Reason;
import com.aque.person.Person;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/** Converte a resposta da Pluggy em ativos do aque. Funções puras: a data da sincronização vem de fora. */
public final class PluggyAssetMapper {

    // posição ACTIVE com data de valor parada há mais que isso é fantasma (já visto em dado real)
    static final int STALE_AFTER_DAYS = 30;

    private static final String STATUS_TOTAL_WITHDRAWAL = "TOTAL_WITHDRAWAL";
    private static final String ACCOUNT_CREDIT = "CREDIT";
    private static final String SUBTYPE_SAVINGS = "SAVINGS_ACCOUNT";
    private static final int MONEY_SCALE = 2;

    private PluggyAssetMapper() {
    }

    public static PluggyMappingResult map(List<PluggyInvestment> investments, List<PluggyAccount> accounts,
                                          PluggyConnectionConfig connection, Person person, LocalDate syncDate) {
        List<Asset> assets = new ArrayList<>();
        List<IgnoredPosition> ignored = new ArrayList<>();

        for (PluggyInvestment investment : investments) {
            Reason reason = ignoreReason(investment, syncDate);
            if (reason != null) {
                ignored.add(new IgnoredPosition(investment.name(), reason));
                continue;
            }
            assets.add(fromInvestment(investment, connection, person));
        }

        for (PluggyAccount account : accounts) {
            if (ACCOUNT_CREDIT.equals(account.type())) {
                ignored.add(new IgnoredPosition(account.name(), Reason.CREDIT_ACCOUNT));
                continue;
            }

            String name = accountName(account, connection);
            if (!isPositive(account.balance())) {
                ignored.add(new IgnoredPosition(name, Reason.ZERO_BALANCE));
                continue;
            }
            assets.add(fromAccount(account, name, connection, person, syncDate));
        }

        return new PluggyMappingResult(assets, ignored);
    }

    // a ordem dos testes é a precedência do contrato: WITHDRAWN → ZERO_BALANCE → STALE
    private static Reason ignoreReason(PluggyInvestment investment, LocalDate syncDate) {
        if (STATUS_TOTAL_WITHDRAWAL.equals(investment.status())) {
            return Reason.WITHDRAWN;
        }
        if (!isPositive(investment.balance())) {
            return Reason.ZERO_BALANCE;
        }
        LocalDate valueDate = datePart(investment.date());
        if (valueDate != null && valueDate.isBefore(syncDate.minusDays(STALE_AFTER_DAYS))) {
            return Reason.STALE;
        }
        return null;
    }

    private static Asset fromInvestment(PluggyInvestment investment, PluggyConnectionConfig connection, Person person) {
        Asset asset = pluggyAsset(connection, person);
        asset.setExternalId(investment.id());
        asset.setName(investment.name());
        asset.setType(assetType(investment.type(), investment.subtype()));
        asset.setCurrentValue(money(investment.balance()));
        asset.setOriginalValue(investment.amountOriginal() == null ? null : money(investment.amountOriginal()));
        asset.setSubtype(investment.subtype());
        asset.setQuantity(investment.quantity());
        asset.setPurchaseDate(datePart(investment.purchaseDate()));
        asset.setValueDate(datePart(investment.date()));
        return asset;
    }

    private static Asset fromAccount(PluggyAccount account, String name, PluggyConnectionConfig connection,
                                     Person person, LocalDate syncDate) {
        Asset asset = pluggyAsset(connection, person);
        asset.setExternalId(account.id());
        asset.setName(name);
        asset.setType(AssetType.CONTA);
        asset.setCurrentValue(money(account.balance()));
        asset.setSubtype(account.subtype());
        asset.setValueDate(syncDate);
        return asset;
    }

    private static Asset pluggyAsset(PluggyConnectionConfig connection, Person person) {
        Asset asset = new Asset();
        asset.setSource(AssetSource.PLUGGY);
        asset.setInstitution(connection.institution());
        asset.setPluggyItemId(connection.itemId());
        asset.setPerson(person);
        return asset;
    }

    private static AssetType assetType(String type, String subtype) {
        if (type == null) {
            return AssetType.OUTRO;
        }
        return switch (type) {
            case "EQUITY" -> "REAL_ESTATE_FUND".equals(subtype) ? AssetType.FUNDO : AssetType.ACAO;
            case "ETF" -> AssetType.ACAO;
            case "MUTUAL_FUND" -> AssetType.FUNDO;
            case "FIXED_INCOME" -> AssetType.RENDA_FIXA;
            default -> AssetType.OUTRO;
        };
    }

    // ponytail: subtipo BANK que não é poupança vira "Conta corrente" — a Pluggy só tem os dois hoje
    private static String accountName(PluggyAccount account, PluggyConnectionConfig connection) {
        String prefix = SUBTYPE_SAVINGS.equals(account.subtype()) ? "Poupança" : "Conta corrente";
        return prefix + " " + connection.institution();
    }

    private static boolean isPositive(BigDecimal value) {
        return value != null && value.signum() > 0;
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(MONEY_SCALE, RoundingMode.HALF_UP);
    }

    private static LocalDate datePart(String dateTime) {
        if (dateTime == null || dateTime.length() < 10) {
            return null;
        }
        try {
            return LocalDate.parse(dateTime.substring(0, 10));
        } catch (DateTimeParseException e) {
            // data fora do formato ISO: a posição entra sem data (e sem o filtro STALE) em vez
            // de derrubar a conexão inteira
            return null;
        }
    }
}
