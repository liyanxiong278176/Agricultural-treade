<script setup lang="ts">
import {AlertTriangle,Info} from 'lucide-vue-next'
import {answer,question,reasonInput} from '../ui'
</script>
<template>
  <div v-if="question" class="modal-shade decision-layer" @click.self="answer(false)">
    <section class="modal decision" role="alertdialog" aria-modal="true" aria-labelledby="decision-title" aria-describedby="decision-detail">
      <h2 id="decision-title"><AlertTriangle v-if="question.danger" class="text-danger"/><Info v-else/>{{question.title}}</h2>
      <p id="decision-detail">{{question.detail}}</p>
      <label v-if="question.reason">{{question.reason}}<textarea v-model="reasonInput" required maxlength="1000" rows="3"/></label>
      <div class="button-row">
        <button data-dismiss @click="answer(false)">{{question.cancel||'取消'}}</button>
        <button :disabled="!!question.reason&&!reasonInput.trim()" :class="question.danger?'destructive':'primary'" @click="answer(true)">{{question.action}}</button>
      </div>
    </section>
  </div>
</template>
