package com.aiassistant.learning.service.assistant;

/** 题型顺序固定为单选、多选、判断、简答，初次配置和多轮调整共用同一套配额计算。 */
final class AssistantQuestionDistribution {
    private AssistantQuestionDistribution() {
    }

    static int[] defaultWeights() {
        return new int[]{3, 0, 1, 1};
    }

    static int[] buildExclusiveQuestionTypeDistribution(int total, String exclusiveQuestionType) {
        int normalizedTotal = Math.max(1, total);
        return switch (exclusiveQuestionType) {
            case "MULTIPLE" -> new int[]{0, normalizedTotal, 0, 0};
            case "JUDGE" -> new int[]{0, 0, normalizedTotal, 0};
            case "SHORT_ANSWER" -> new int[]{0, 0, 0, normalizedTotal};
            default -> new int[]{normalizedTotal, 0, 0, 0};
        };
    }

    static int[] distributeMissingQuestionTypes(
            int total,
            boolean singleSpecified,
            boolean multipleSpecified,
            boolean judgeSpecified,
            boolean shortAnswerSpecified
    ) {
        return distributeByWeights(total, new int[]{
                singleSpecified ? 0 : 3,
                // 只有多选题尚未指定时，将剩余题量分配给它，保留其余显式数量。
                !multipleSpecified && singleSpecified && judgeSpecified && shortAnswerSpecified ? 1 : 0,
                judgeSpecified ? 0 : 1,
                shortAnswerSpecified ? 0 : 1
        });
    }

    static int[] distributeByWeights(int total, int[] weights) {
        int[] results = new int[weights.length];
        if (total <= 0) {
            return results;
        }
        int weightSum = 0;
        for (int weight : weights) {
            weightSum += Math.max(0, weight);
        }
        if (weightSum <= 0) {
            results[0] = total;
            return results;
        }

        double[] remainders = new double[weights.length];
        int allocated = 0;
        for (int index = 0; index < weights.length; index++) {
            if (weights[index] <= 0) {
                continue;
            }
            double raw = (double) total * weights[index] / weightSum;
            results[index] = (int) Math.floor(raw);
            remainders[index] = raw - results[index];
            allocated += results[index];
        }

        int remaining = total - allocated;
        while (remaining > 0) {
            int bestIndex = pickRemainderIndex(remainders, weights);
            results[bestIndex] += 1;
            remainders[bestIndex] = 0;
            remaining--;
        }
        return results;
    }

    private static int pickRemainderIndex(double[] remainders, int[] weights) {
        int bestIndex = 0;
        double bestRemainder = Double.NEGATIVE_INFINITY;
        for (int index = 0; index < remainders.length; index++) {
            if (weights[index] <= 0) {
                continue;
            }
            if (remainders[index] > bestRemainder) {
                bestRemainder = remainders[index];
                bestIndex = index;
            }
        }
        return bestIndex;
    }
}
