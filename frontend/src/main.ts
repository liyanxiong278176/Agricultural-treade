import { createApp } from 'vue'
import App from './App.vue'
import './style.css'
import './workbench.css'
import './experience.css'
import './ledger-design.css'
import {installDialogAccessibility} from './dialog-accessibility'
import {clearRetiredMapData} from './farm'
void clearRetiredMapData().finally(()=>{createApp(App).mount('#app');installDialogAccessibility()})
