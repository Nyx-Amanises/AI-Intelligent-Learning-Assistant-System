<template>
  <div class="study-landscape" aria-hidden="true">
    <picture class="study-landscape__picture">
      <source media="(max-width: 760px)" :srcset="horizonMobile" />
      <img
        class="study-landscape__image"
        :src="horizonWide"
        alt=""
        width="1800"
        height="760"
        fetchpriority="high"
        decoding="async"
        draggable="false"
      />
    </picture>
  </div>
</template>

<script setup lang="ts">
import horizonWide from '@/assets/scenery/home-horizon-wide.webp'
import horizonMobile from '@/assets/scenery/home-horizon-mobile.webp'
</script>

<style scoped>
.study-landscape {
  position: relative;
  display: block;
  width: 100%;
  height: 100%;
  overflow: hidden;
  background: #edf0f1;
}

.study-landscape__picture,
.study-landscape__image {
  display: block;
  width: 100%;
  height: 100%;
}

.study-landscape__image {
  object-fit: cover;
  object-position: center 46%;
}

.study-landscape::after {
  position: absolute;
  inset: 0;
  background: linear-gradient(
    180deg,
    rgb(255 255 255 / 54%) 0%,
    rgb(255 255 255 / 26%) 46%,
    rgb(255 255 255 / 44%) 100%
  );
  content: '';
  pointer-events: none;
}

@media (max-width: 760px) {
  .study-landscape__image {
    object-position: center 42%;
  }
  .study-landscape::after {
    background: linear-gradient(
      180deg,
      rgb(255 255 255 / 42%) 0%,
      rgb(255 255 255 / 16%) 45%,
      rgb(255 255 255 / 34%) 100%
    );
  }
}

:global([data-theme='eye-care'] .study-landscape::after) {
  background: linear-gradient(
    180deg,
    rgb(245 242 230 / 62%) 0%,
    rgb(245 242 230 / 34%) 48%,
    rgb(245 242 230 / 54%) 100%
  );
}
</style>
