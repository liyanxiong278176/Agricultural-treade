import {init,use} from 'echarts/core'
import {BarChart,PieChart,LineChart} from 'echarts/charts'
import {GridComponent,TooltipComponent,LegendComponent} from 'echarts/components'
import {CanvasRenderer} from 'echarts/renderers'

use([BarChart,PieChart,LineChart,GridComponent,TooltipComponent,LegendComponent,CanvasRenderer])
export {init}
