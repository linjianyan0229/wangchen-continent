package com.wangchen.alchemy;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.common.BusinessException;
import com.wangchen.gamedata.GameDataRegistry;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/** Server-only resources. Never put exam rows or the graded snapshot into the public game bundle. */
@Component
public final class AlchemyCatalog {
    record Bank(List<Question> generalChemistry, List<Question> chemicalEquations,
                List<Question> intermediateGeneralChemistry, List<Question> intermediateChemicalEquations,
                List<Question> seniorGeneralChemistry, List<Question> seniorChemicalEquations,
                List<Question> masterGeneralChemistry, List<Question> masterChemicalEquations,
                List<Question> grandmasterGeneralChemistry, List<Question> grandmasterChemicalEquations) {
        List<List<Question>> sections(AlchemyRank target) {
            return switch (target) {
                case JUNIOR_ALCHEMIST -> List.of(generalChemistry, chemicalEquations);
                case INTERMEDIATE_ALCHEMIST -> List.of(intermediateGeneralChemistry, intermediateChemicalEquations);
                case SENIOR_ALCHEMIST -> List.of(seniorGeneralChemistry, seniorChemicalEquations);
                case MASTER_ALCHEMIST -> List.of(masterGeneralChemistry, masterChemicalEquations);
                case GRANDMASTER_ALCHEMIST -> List.of(grandmasterGeneralChemistry, grandmasterChemicalEquations);
                case NONE -> throw new IllegalArgumentException("无效考核阶位");
            };
        }
    }
    record Question(String question, List<String> options, @JsonProperty(required = true) int answerIndex,
                    String explanation) {}
    record Recipe(String code, String name, String outputItemCode, int requiredRealmOrder, int spiritStones,
                  int successPercent, int critPercent, List<AlchemyMaterial> materials, AlchemyRank requiredAlchemyRank) {}
    public record AlchemyMaterial(String itemCode, int quantity) {}
    private final SecureRandom random = new SecureRandom();
    private final Bank bank;
    private final List<Recipe> recipes;

    AlchemyCatalog(ObjectMapper json, GameDataRegistry data) throws IOException {
        var reader = json.reader().with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES,
                DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES, DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES)
                .without(DeserializationFeature.ACCEPT_FLOAT_AS_INT);
        try (var exam = new ClassPathResource("game-data/alchemy_exam.json").getInputStream();
             var book = new ClassPathResource("game-data/recipes.json").getInputStream()) {
            bank = reader.forType(Bank.class).readValue(exam);
            Recipe[] rows = reader.forType(Recipe[].class).readValue(book);
            recipes = List.of(rows);
        }
        Set<String> prompts = new HashSet<>();
        for (var rank : java.util.EnumSet.complementOf(java.util.EnumSet.of(AlchemyRank.NONE))) {
            for (var section : bank.sections(rank)) validate(section, prompts, rank == AlchemyRank.JUNIOR_ALCHEMIST ? 25 : 15);
        }
        validateRecipes(data);
    }

    private static void validate(List<Question> section, Set<String> prompts, int minimum) {
            if (section.size() < minimum) throw new IllegalStateException("炼丹题库数量不足");
            for (var q : section) {
                if (q.question().isBlank() || !prompts.add(q.question()) || q.explanation().isBlank()
                        || q.options().size() != 4 || new HashSet<>(q.options()).size() != 4
                        || q.options().stream().anyMatch(String::isBlank) || q.answerIndex() < 0 || q.answerIndex() > 3)
                    throw new IllegalStateException("炼丹考题格式错误或题目重复");
            }
    }

    private void validateRecipes(GameDataRegistry data) {
        var view = data.readView();
        Set<String> codes = new HashSet<>();
        Set<String> outputs = new HashSet<>();
        if (recipes.size() < 4 || recipes.size() > 200) throw new IllegalStateException("丹方数量须为 4 至 200 种");
        for (var recipe : recipes) {
            if (!codes.add(recipe.code()) || !outputs.add(recipe.outputItemCode()) || recipe.name().isBlank()
                    || recipe.requiredAlchemyRank() == AlchemyRank.NONE || recipe.requiredRealmOrder() < 1 || recipe.spiritStones() <= 0 || recipe.materials().size() != 3
                    || recipe.successPercent() < 1 || recipe.successPercent() > 98
                    || recipe.critPercent() < 0 || recipe.critPercent() > 100
                    || !"ELIXIR".equals(view.require("items", recipe.outputItemCode()).path("category").asText()))
                throw new IllegalStateException("无效丹方：" + recipe.code());
            Set<String> materials = new HashSet<>();
            for (var material : recipe.materials()) {
                if (!materials.add(material.itemCode()) || material.quantity() <= 0
                        || !"MATERIAL".equals(view.require("items", material.itemCode()).path("category").asText()))
                    throw new IllegalStateException("丹方材料无效：" + recipe.code());
            }
        }
    }

    List<Question> draw(AlchemyRank target) {
        List<Question> paper = new ArrayList<>(10);
        for (var section : bank.sections(target)) {
            var pool = new ArrayList<>(section);
            Collections.shuffle(pool, random);
            for (var q : pool.subList(0, 5)) {
                var choices = new ArrayList<>(q.options());
                Collections.shuffle(choices, random);
                int answer = choices.indexOf(q.options().get(q.answerIndex()));
                paper.add(new Question(q.question(), List.copyOf(choices), answer, q.explanation()));
            }
        }
        return List.copyOf(paper);
    }

    List<Recipe> recipes() { return recipes; }

    Recipe recipe(String code) {
        return recipes.stream().filter(r -> r.code().equals(code)).findFirst()
                .orElseThrow(() -> new BusinessException(400, "请选择有效丹方"));
    }
}
